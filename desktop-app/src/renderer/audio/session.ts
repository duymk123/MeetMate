import type { AccessToken } from '@shared/ipc'
import { getAccessToken, renewAccessToken } from '@/lib/auth/access-token'
import { authBridge } from '@/lib/auth/bridge'
import { session } from '@/lib/auth/session'
import {
  createAudioStream,
  type AudioSocket,
  type AudioStreamEvent,
  type AudioStreamStatus,
} from '@/lib/realtime/audio-stream'
import { createStore, type ReadableStore } from '@/lib/store'
import { openCapture, type Capture, type CaptureOptions } from './capture'

// Phiên gửi audio của một cuộc họp (UC-MEET-05 bước 5, UC-TRANS-01, mục "Thu âm" của desktop.md). Phòng họp gọi
// startAudioSession khi cuộc họp LIVE và JoinResult.sendsAudio đúng; mỗi lúc chỉ một phiên. Phiên tự dừng khi
// đăng xuất, gửi token mới khi main làm mới token.

export type LiveCaptureMode = 'PER_DEVICE' | 'HOST_LOOPBACK' | 'ROOM'

export interface AudioSessionOptions {
  meetingId: string
  /** `MeetingDetail.startedAt`: `capturedAtMs` tính từ mốc này. */
  startedAt: string
  /** `MeetingDetail.captureMode`. HOST_LOOPBACK thêm âm thanh hệ thống. */
  captureMode: LiveCaptureMode
  /** Mic chọn ở SCR-10 (getPreferredMic); không có thì mic mặc định. */
  deviceId?: string | null
  /** Đồng hồ server trừ đồng hồ máy, từ clockOffsetFromDate với header `Date` của `POST /join`. Mặc định 0. */
  clockOffsetMs?: number
  /** Vào phòng khi cuộc họp đang PAUSED: chưa gửi tới khi resume(). */
  paused?: boolean
  /** Vào phòng với mic MeetMate đang tắt. */
  muted?: boolean
  /** Sự kiện của luồng (bản tạm, phiên âm chậm, mất audio, dừng hẳn) và mic bị rút. */
  onEvent?(event: AudioSessionEvent): void
}

export type AudioSessionEvent = AudioStreamEvent | { type: 'mic-ended' }

// SCR-11 có thể mở trước hoặc sau khi phiên thu bắt đầu. Không lưu lại nội dung bản tạm.
const audioEvents = new EventTarget()

export type SessionUpdate = AudioSessionEvent | { type: 'released' }

export function subscribeAudioSession(meetingId: string, listener: (event: SessionUpdate) => void) {
  const receive = (event: Event) => listener((event as CustomEvent<SessionUpdate>).detail)
  audioEvents.addEventListener(meetingId, receive)
  return () => audioEvents.removeEventListener(meetingId, receive)
}

export interface AudioSession {
  readonly meetingId: string
  status: ReadableStore<AudioStreamStatus>
  /** Mức âm lượng mic 0 đến 1, cho chỉ báo đang nói ở SCR-11. */
  level: ReadableStore<number>
  /** Nút "Tắt mic MeetMate" (UC-MEET-05 A5): ngừng gửi, giữ kết nối và mic. */
  setMuted(muted: boolean): void
  /** Cuộc họp chuyển PAUSED (`offsetMs` của MeetingStateMessage): ngừng gửi, bỏ khung thu từ mốc tạm dừng. */
  pause(pausedAtMs: number): void
  /** Cuộc họp LIVE lại. */
  resume(): void
  /** Rời phòng, cuộc họp kết thúc: đóng /ws/audio, tắt mic. */
  stop(): Promise<void>
}

export interface AudioSessionDeps {
  openCapture(options: CaptureOptions): Promise<Capture>
  webSocketFactory?(url: string): AudioSocket
  wsBaseUrl(): string
  getToken(): Promise<string | null>
  renewToken(): Promise<string | null>
  onTokenRefreshed(listener: (token: AccessToken) => void): () => void
  onSignedOut(listener: () => void): () => void
  clientSessionId(): string
}

let appSessionId: string | null = null

const defaultDeps: AudioSessionDeps = {
  openCapture,
  wsBaseUrl: () => import.meta.env.VITE_WS_BASE_URL,
  getToken: getAccessToken,
  renewToken: renewAccessToken,
  onTokenRefreshed: (listener) => authBridge()?.onTokenRefreshed(listener) ?? (() => undefined),
  onSignedOut: (listener) =>
    session.subscribe(() => {
      if (session.get().status === 'anonymous') listener()
    }),
  // OpenAPI ai-service: UUID mỗi lần mở app.
  clientSessionId: () => (appSessionId ??= crypto.randomUUID()),
}

/**
 * Số thứ tự khung theo cuộc họp, trong một lần mở app: vào lại cùng cuộc họp thì đếm tiếp, để server không bỏ khung
 * mới vì trùng `seq` với khung trước khi rời phòng.
 */
const nextSeqByMeeting = new Map<string, number>()

function peekSeq(meetingId: string): number {
  return nextSeqByMeeting.get(meetingId) ?? 0
}

function takeSeq(meetingId: string): number {
  const seq = nextSeqByMeeting.get(meetingId) ?? 0
  nextSeqByMeeting.set(meetingId, seq + 1)
  return seq
}

let active: AudioSession | null = null

/** Phiên đang chạy, nếu có. */
export function activeAudioSession(): AudioSession | null {
  return active
}

/** Ném CaptureError khi không mở được mic hoặc loopback (UC-MEET-05 E5): người dùng vẫn ở trong phòng. */
export async function startAudioSession(
  options: AudioSessionOptions,
  deps: AudioSessionDeps = defaultDeps,
): Promise<AudioSession> {
  await active?.stop()

  const startedAtMs = Date.parse(options.startedAt)
  if (Number.isNaN(startedAtMs)) throw new Error('startedAt không hợp lệ')
  const clockOffsetMs = options.clockOffsetMs ?? 0
  const level = createStore(0)
  let muted = options.muted ?? false
  let paused = options.paused ?? false
  let stopped = false
  let capture: Capture | null = null
  const unbind: (() => void)[] = []

  const emit = (event: AudioSessionEvent): void => {
    audioEvents.dispatchEvent(new CustomEvent(options.meetingId, { detail: event }))
    try {
      options.onEvent?.(event)
    } catch {
      console.warn('[audio] Lỗi trong hàm xử lý sự kiện của phiên audio')
    }
  }

  const base = deps.wsBaseUrl().replace(/\/+$/, '')
  const stream = createAudioStream({
    url: `${base}/ws/audio?meetingId=${encodeURIComponent(options.meetingId)}`,
    clientSessionId: deps.clientSessionId(),
    firstSeq: peekSeq(options.meetingId),
    getToken: deps.getToken,
    renewToken: deps.renewToken,
    webSocketFactory: deps.webSocketFactory,
    onEvent: (event) => {
      // Luồng dừng hẳn (cuộc họp kết thúc, bị xóa khỏi nhóm...): tắt mic luôn.
      if (event.type === 'stopped') void release()
      emit(event)
    },
  })

  async function release(): Promise<void> {
    if (stopped) return
    stopped = true
    audioEvents.dispatchEvent(new CustomEvent(options.meetingId, { detail: { type: 'released' } }))
    for (const off of unbind.splice(0)) off()
    stream.stop()
    if (active === audioSession) active = null
    await capture?.stop()
  }

  const audioSession: AudioSession = {
    meetingId: options.meetingId,
    status: stream.status,
    level,
    setMuted(value) {
      muted = value
    },
    pause(pausedAtMs) {
      paused = true
      stream.dropFrom(pausedAtMs)
    },
    resume() {
      paused = false
    },
    stop: release,
  }
  active = audioSession
  unbind.push(deps.onTokenRefreshed((token) => stream.updateToken(token.accessToken)))
  unbind.push(deps.onSignedOut(() => void release()))

  try {
    capture = await deps.openCapture({
      deviceId: options.deviceId,
      loopback: options.captureMode === 'HOST_LOOPBACK' ? { meetingId: options.meetingId } : undefined,
      onLevel: (value) => level.set(value),
      onEnded: () => emit({ type: 'mic-ended' }),
      onFrame: (frame) => {
        if (stopped || muted || paused) return
        const capturedAtMs = Math.round(frame.capturedAt + clockOffsetMs - startedAtMs)
        // Khung thu trước startedAt (đồng hồ máy lệch) server cũng không dùng.
        if (capturedAtMs < 0) return
        stream.send({ seq: takeSeq(options.meetingId), capturedAtMs, pcm: frame.pcm })
      },
    })
  } catch (error) {
    await release()
    throw error
  }
  if (stopped) {
    // Đăng xuất hoặc phiên mới thay trong lúc chờ mic.
    await capture.stop()
    return audioSession
  }
  stream.start()
  return audioSession
}
