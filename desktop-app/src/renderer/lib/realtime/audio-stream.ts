import { FRAME_MS, SAMPLE_RATE } from '@/audio/pcm'
import { createStore, type ReadableStore } from '@/lib/store'
import { AUDIO_BUFFER_MS, createFrameBuffer } from './audio-buffer'
import { encodeAudioFrame, type AudioFrame } from './audio-frame'

// Luồng audio trực tiếp tới /ws/audio (giao thức và bảng mã đóng trong OpenAPI ai-service, mục "Thu âm" của
// desktop.md, UC-TRANS-01). Frame đầu mang access token, nhận `ready` rồi mới gửi khung. Khung chưa được `ack`
// nằm trong bộ đệm V09; mất kết nối thì mở lại với `resumeFromSeq = lastAckSeq + 1` và gửi lại từ đó.
// Không ghi audio, bản tạm hay token ra log (BR-TRANS-05, P13, C08).

export type AudioStreamStatus = 'idle' | 'connecting' | 'streaming' | 'reconnecting' | 'stopped'

/** Lý do luồng dừng hẳn, theo bảng mã đóng của OpenAPI ai-service. */
export type AudioStopReason =
  /** 4403: người dùng bị xóa khỏi nhóm hoặc bị khóa. Màn hình rời phòng (UC-TRANS-01 E4). */
  | 'FORBIDDEN'
  /** 4409: `CONSENT_REQUIRED`, `INVALID_STATE`, `AUDIO_SOURCE_NOT_ALLOWED` (trong `detail`). Màn hình tải lại trạng thái. */
  | 'RELOAD_STATE'
  /** 4410: cuộc họp kết thúc (UC-TRANS-01 E3). */
  | 'MEETING_ENDED'
  /** 4429: đã có luồng khác của cùng người dùng, máy này dừng gửi. */
  | 'DUPLICATE_STREAM'
  /** Frame `ready` không phải 16 kHz, mono, khung tối thiểu 200 ms: desktop và ai-service lệch hợp đồng. */
  | 'PROTOCOL_MISMATCH'
  /** Không còn access token: phiên đăng nhập đã kết thúc. */
  | 'NO_SESSION'

export type AudioStreamEvent =
  /** Bản tạm, chỉ người nói thấy (UC-TRANS-01 bước 6). Không ghi ra log. */
  | { type: 'partial'; text: string; startMs: number }
  /** "Phiên âm đang chậm" (UC-TRANS-01 A7). */
  | { type: 'lagging'; lagging: boolean }
  /** Bộ đệm V09 đầy, bỏ khung cũ nhất: "Mất một phần âm thanh" (UC-TRANS-01 A1). */
  | { type: 'dropped'; frames: number }
  | { type: 'stopped'; reason: AudioStopReason; detail?: string }

export type AudioSocket = Pick<
  WebSocket,
  'readyState' | 'binaryType' | 'onopen' | 'onmessage' | 'onclose' | 'onerror' | 'send' | 'close'
>

export interface AudioStreamOptions {
  /** Địa chỉ đầy đủ, gồm `?meetingId=`. */
  url: string
  /** UUID mỗi lần mở app (OpenAPI ai-service). */
  clientSessionId: string
  /**
   * Seq của khung đầu tiên luồng này sẽ gửi. Vào lại cuộc họp trong cùng lần mở app thì seq chạy tiếp, khung cũ
   * không gửi lại nữa: lần nối đầu báo `resumeFromSeq` bằng số này. Mặc định 0.
   */
  firstSeq?: number
  getToken(): Promise<string | null>
  /** Hỏi main token mới, dùng sau mã đóng 4401. */
  renewToken(): Promise<string | null>
  onEvent?(event: AudioStreamEvent): void
  /** Test truyền WebSocket giả. */
  webSocketFactory?(url: string): AudioSocket
  warn?(message: string): void
  /** Chờ giữa các lần nối lại: 1, 2, 4, 8, 16, rồi mỗi 30 giây (như STOMP, mục "Realtime" của desktop.md). */
  retryDelaysMs?: readonly number[]
  /** Mở được socket mà không có `ready` sau chừng này thì đóng, nối lại. */
  readyTimeoutMs?: number
}

export interface AudioStream {
  /** Bắt đầu nối. Khung gửi trước đó nằm chờ trong bộ đệm. */
  start(): void
  /** Thêm khung mới nhất: gửi ngay nếu đang nối, không thì giữ trong bộ đệm. */
  send(frame: AudioFrame): void
  /** Tạm dừng họp: bỏ khung thu từ mốc tạm dừng chưa gửi được (UC-MEET-07 bước 4). */
  dropFrom(capturedAtMs: number): void
  /** Main có token mới: gửi `{"type":"token"}` trước khi token cũ hết hạn (bước 7 giao thức). */
  updateToken(accessToken: string): void
  /** Rời phòng, đăng xuất: đóng kết nối, bỏ bộ đệm. Không phát sự kiện `stopped`. */
  stop(): void
  status: ReadableStore<AudioStreamStatus>
}

const RETRY_DELAYS_MS = [1_000, 2_000, 4_000, 8_000, 16_000, 30_000] as const
const READY_TIMEOUT_MS = 10_000
const NORMAL_CLOSURE = 1000
const OPEN = 1

/** Mã đóng dừng hẳn; mã khác (4401, 4503, mất mạng) thì nối lại. */
const TERMINAL_CLOSE: Readonly<Record<number, AudioStopReason>> = {
  4403: 'FORBIDDEN',
  4409: 'RELOAD_STATE',
  4410: 'MEETING_ENDED',
  4429: 'DUPLICATE_STREAM',
}
const UNAUTHORIZED_CLOSE = 4401

function defaultSocket(url: string): AudioSocket {
  return new WebSocket(url)
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null
}

export function createAudioStream(options: AudioStreamOptions): AudioStream {
  const warn = options.warn ?? ((message: string) => console.warn(`[audio] ${message}`))
  const openSocket = options.webSocketFactory ?? defaultSocket
  const delays = options.retryDelaysMs ?? RETRY_DELAYS_MS
  const readyTimeoutMs = options.readyTimeoutMs ?? READY_TIMEOUT_MS
  const buffer = createFrameBuffer(AUDIO_BUFFER_MS / FRAME_MS)
  const status = createStore<AudioStreamStatus>('idle')

  let socket: AudioSocket | null = null
  let ready = false
  let lastAckSeq = (options.firstSeq ?? 0) - 1
  let attempt = 0
  let renewNext = false
  let started = false
  let stopped = false
  let retryTimer: ReturnType<typeof setTimeout> | null = null
  let readyTimer: ReturnType<typeof setTimeout> | null = null

  function emit(event: AudioStreamEvent): void {
    try {
      options.onEvent?.(event)
    } catch {
      warn('Lỗi trong hàm xử lý sự kiện audio')
    }
  }

  function clearTimers(): void {
    if (retryTimer) clearTimeout(retryTimer)
    if (readyTimer) clearTimeout(readyTimer)
    retryTimer = null
    readyTimer = null
  }

  /** Bỏ socket hiện tại, không để sự kiện của nó tác động tiếp. */
  function dropSocket(code = NORMAL_CLOSURE): void {
    const current = socket
    socket = null
    ready = false
    if (!current) return
    current.onopen = null
    current.onmessage = null
    current.onclose = null
    current.onerror = null
    try {
      current.close(code)
    } catch {
      // Socket đã đóng.
    }
  }

  function finish(reason: AudioStopReason | null, detail?: string): void {
    if (stopped) return
    stopped = true
    clearTimers()
    dropSocket()
    buffer.clear()
    status.set('stopped')
    if (reason) emit(detail ? { type: 'stopped', reason, detail } : { type: 'stopped', reason })
  }

  function scheduleRetry(): void {
    if (stopped) return
    clearTimers()
    status.set('reconnecting')
    const delay = delays[Math.min(attempt, delays.length - 1)] ?? 30_000
    attempt += 1
    retryTimer = setTimeout(() => {
      retryTimer = null
      void connect()
    }, delay)
  }

  function sendFrame(target: AudioSocket, frame: AudioFrame): void {
    target.send(encodeAudioFrame(frame))
  }

  function onReady(target: AudioSocket, message: Record<string, unknown>): void {
    if (
      message.sampleRate !== SAMPLE_RATE ||
      message.channels !== 1 ||
      typeof message.maxFrameMs !== 'number' ||
      message.maxFrameMs < FRAME_MS
    ) {
      warn('Frame ready không khớp 16 kHz, mono, khung 200 ms')
      finish('PROTOCOL_MISMATCH')
      return
    }
    if (readyTimer) clearTimeout(readyTimer)
    readyTimer = null
    if (typeof message.lastAckSeq === 'number') lastAckSeq = Math.max(lastAckSeq, message.lastAckSeq)
    buffer.ack(lastAckSeq)
    ready = true
    attempt = 0
    status.set('streaming')
    // Gửi lại mọi khung server chưa lưu, rồi khung mới đi thẳng qua send().
    for (const frame of buffer.after(lastAckSeq)) sendFrame(target, frame)
  }

  function onMessage(target: AudioSocket, data: unknown): void {
    if (typeof data !== 'string') return
    let message: unknown
    try {
      message = JSON.parse(data)
    } catch {
      warn('Bỏ qua message không đọc được')
      return
    }
    if (!isRecord(message)) return
    switch (message.type) {
      case 'ready':
        onReady(target, message)
        return
      case 'ack':
        if (typeof message.seq !== 'number') return
        lastAckSeq = Math.max(lastAckSeq, message.seq)
        buffer.ack(lastAckSeq)
        return
      case 'partial':
        if (typeof message.text === 'string' && typeof message.startMs === 'number') {
          emit({ type: 'partial', text: message.text, startMs: message.startMs })
        }
        return
      case 'status':
        if (typeof message.transcriptionLagging === 'boolean') {
          emit({ type: 'lagging', lagging: message.transcriptionLagging })
        }
        return
      default:
        // Loại message mới của ai-service: bỏ qua để desktop cũ vẫn chạy.
        return
    }
  }

  function onClose(code: number, reason: string): void {
    socket = null
    ready = false
    if (readyTimer) clearTimeout(readyTimer)
    readyTimer = null
    const terminal = TERMINAL_CLOSE[code]
    if (terminal) {
      finish(terminal, terminal === 'RELOAD_STATE' && reason ? reason : undefined)
      return
    }
    // 4401: token bị từ chối, lần mở sau hỏi main token mới. 4503, mất mạng: giữ bộ đệm, thử lại.
    if (code === UNAUTHORIZED_CLOSE) renewNext = true
    scheduleRetry()
  }

  async function connect(): Promise<void> {
    if (stopped) return
    let token: string | null
    try {
      token = renewNext ? await options.renewToken() : await options.getToken()
      renewNext = false
    } catch {
      // Main chưa làm mới được (mất mạng): chờ rồi hỏi lại.
      renewNext = true
      scheduleRetry()
      return
    }
    if (stopped) return
    if (token === null) {
      finish('NO_SESSION')
      return
    }

    const target = openSocket(options.url)
    target.binaryType = 'arraybuffer'
    socket = target
    ready = false
    target.onopen = () => {
      if (socket !== target) return
      // Phải tới trong 5 giây sau khi mở (bước 1 giao thức).
      target.send(
        JSON.stringify({
          type: 'auth',
          accessToken: token,
          clientSessionId: options.clientSessionId,
          resumeFromSeq: lastAckSeq + 1,
        }),
      )
      readyTimer = setTimeout(() => {
        readyTimer = null
        if (socket !== target || ready) return
        warn('Không nhận được frame ready, nối lại')
        dropSocket()
        scheduleRetry()
      }, readyTimeoutMs)
    }
    target.onmessage = (event) => {
      if (socket === target) onMessage(target, event.data)
    }
    target.onclose = (event) => {
      if (socket === target) onClose(event.code, event.reason)
    }
    target.onerror = () => {
      // onclose luôn chạy sau onerror; xử lý ở đó.
    }
  }

  return {
    status,

    start() {
      if (started || stopped) return
      started = true
      status.set('connecting')
      void connect()
    },

    send(frame) {
      if (stopped) return
      const dropped = buffer.push(frame)
      if (dropped > 0) emit({ type: 'dropped', frames: dropped })
      if (ready && socket && socket.readyState === OPEN) sendFrame(socket, frame)
    },

    dropFrom(capturedAtMs) {
      buffer.dropFrom(capturedAtMs)
    },

    updateToken(accessToken) {
      if (!ready || !socket || socket.readyState !== OPEN) return
      socket.send(JSON.stringify({ type: 'token', accessToken }))
    },

    stop() {
      finish(null)
    },
  }
}
