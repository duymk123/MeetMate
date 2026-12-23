import type { HeadPose } from '@/lib/focus/head-pose'
import type { VisionMessage, VisionRequest } from '@/workers/focus-vision.worker'

// Camera cho S2, S3 (mục "S2, S3. Camera" của focus-engine.md). Chỉ mở khi cuộc họp bật camera (C05). Khung hình đi
// thẳng từ camera sang Web Worker; trang chỉ nhận lại có khuôn mặt hay không và góc quay đầu.

export type CameraProblem =
  /** Windows chặn camera với ứng dụng máy tính (UC-FOCUS-02 E1). */
  | 'PERMISSION_DENIED'
  | 'NOT_FOUND'
  /** Ứng dụng khác đang giữ camera, hoặc lỗi thiết bị. */
  | 'IN_USE'
  /** Camera mở được nhưng không có hình, hoặc bị ngắt giữa chừng. */
  | 'NO_FRAMES'
  /** Không nạp được phần nhận diện khuôn mặt. */
  | 'VISION_FAILED'

export class CameraError extends Error {
  constructor(readonly problem: CameraProblem) {
    super(problem)
    this.name = 'CameraError'
  }
}

/** `at`: lúc xử lý khung hình, epoch ms theo đồng hồ máy. */
export type CameraSample = { at: number } & HeadPose

export interface CameraHandlers {
  /** Camera đã mở. Chỉ dùng để vẽ ô "Camera của bạn" trên chính máy này, không gửi đi (P14). */
  onStream?(stream: MediaStream): void
  onSample(sample: CameraSample): void
  /** Đang chạy thì hỏng. Không gọi nữa sau hàm này. */
  onFailed(problem: CameraProblem): void
}

/**
 * Mở camera và bắt đầu nhận diện. Trả hàm tắt; ném `CameraError` khi không mở được. `inCall`: đang trong cuộc gọi của
 * MeetMate, camera có thể dùng chung với cuộc gọi.
 */
export type OpenCamera = (handlers: CameraHandlers, inCall?: boolean) => Promise<() => void>

// DOM của TypeScript chưa khai MediaStreamTrackProcessor; Chromium có sẵn.
declare class MediaStreamTrackProcessor {
  constructor(init: { track: MediaStreamTrack; maxBufferSize?: number })
  readonly readable: ReadableStream<VideoFrame>
}

const CONSTRAINTS: MediaTrackConstraints = {
  width: { ideal: 640 },
  height: { ideal: 480 },
  // Worker chỉ lấy 2 khung mỗi giây; tốc độ này đủ cho ô xem camera mà máy đỡ phải giải mã hình.
  frameRate: { ideal: 15 },
}
// Chromium giữ camera ở cỡ của lần mở đầu tiên: giám sát mở trước ở cỡ nhỏ thì hình cuộc gọi cũng nhỏ theo. Trong
// cuộc gọi nên xin đúng cỡ cuộc gọi dùng (h540 của LiveKit).
const IN_CALL_CONSTRAINTS: MediaTrackConstraints = {
  width: { ideal: 960 },
  height: { ideal: 540 },
  frameRate: { ideal: 25 },
}

function problemOf(error: unknown): CameraProblem {
  const name = error instanceof DOMException ? error.name : ''
  if (name === 'NotAllowedError' || name === 'SecurityError') return 'PERMISSION_DENIED'
  if (name === 'NotFoundError' || name === 'OverconstrainedError') return 'NOT_FOUND'
  return 'IN_USE'
}

export const openCamera: OpenCamera = async ({ onStream, onSample, onFailed }, inCall = false) => {
  if (!navigator.mediaDevices?.getUserMedia) throw new CameraError('NOT_FOUND')
  let stream: MediaStream
  try {
    stream = await navigator.mediaDevices.getUserMedia({ video: inCall ? IN_CALL_CONSTRAINTS : CONSTRAINTS, audio: false })
  } catch (error) {
    throw new CameraError(problemOf(error))
  }
  const stopTracks = (): void => stream.getTracks().forEach((track) => track.stop())
  const [track] = stream.getVideoTracks()
  let worker: Worker | null = null
  const close = (): void => {
    stopTracks()
    worker?.terminate()
    worker = null
  }
  try {
    if (!track) throw new CameraError('NOT_FOUND')
    const opened = new Worker(new URL('../../workers/focus-vision.worker.ts', import.meta.url), { type: 'module' })
    worker = opened
    const fail = (problem: CameraProblem): void => {
      if (!worker) return
      close()
      onFailed(problem)
    }
    opened.onmessage = ({ data }: MessageEvent<VisionMessage>) => {
      if (data.type === 'failed') return fail('VISION_FAILED')
      const { at, facePresent, yaw, pitch } = data
      if (worker) onSample({ at, facePresent, yaw, pitch })
    }
    opened.onerror = () => fail('VISION_FAILED')
    // Rút camera hoặc Windows thu hồi quyền giữa chừng. Tự gọi `stop` thì trình duyệt không phát sự kiện này.
    track.addEventListener('ended', () => fail('NO_FRAMES'))
    const { readable } = new MediaStreamTrackProcessor({ track, maxBufferSize: 1 })
    const request: VisionRequest = { frames: readable }
    opened.postMessage(request, [readable])
    onStream?.(stream)
    return close
  } catch (error) {
    close()
    throw error instanceof CameraError ? error : new CameraError('VISION_FAILED')
  }
}

/** Chờ giữa các lần tự mở lại camera. */
const REOPEN_MS = 30_000
/** Không có hình trong chừng này thì coi như camera không chạy. Đủ cho webcam khởi động chậm và nạp model. */
const NO_FRAMES_MS = 10_000
/** Hai nhịp cách nhau quá chừng này là máy vừa ngủ: hình cũ không có nghĩa là camera hỏng. */
const SLEEP_GAP_MS = 5_000

/** Giữ camera chạy trong lúc giám sát: tự mở lại khi hỏng, báo lý do khi không dùng được. */
export interface CameraWatch {
  /** Bật camera. Đang bật rồi thì không làm gì. */
  start(): void
  /** Tắt camera ngay (đèn báo tắt), thôi tự mở lại. */
  stop(): void
  /** Gọi mỗi giây trong lúc bật. */
  tick(): void
  /** Nút "Thử lại camera". Xong khi lần mở này có kết quả. */
  retry(): Promise<void>
  /** Mẫu mới nhất của lượt đang chạy. */
  sample(): CameraSample | null
  /** Luồng hình đang mở, để vẽ ô "Camera của bạn". `null` khi camera tắt hoặc hỏng. */
  stream(): MediaStream | null
  /** Lý do camera không dùng được. Giữ nguyên tới khi có hình lại, để không báo chập chờn trong lúc thử lại. */
  problem(): CameraProblem | null
}

export function createCameraWatch(open: OpenCamera = openCamera): CameraWatch {
  let running = false
  /** Tăng mỗi lần mở hoặc đóng: kết quả của lần mở cũ về muộn thì bỏ. */
  let attempt = 0
  let close: (() => void) | null = null
  let sample: CameraSample | null = null
  let stream: MediaStream | null = null
  let problem: CameraProblem | null = null
  let reopenAt: number | null = null
  let seenAt = 0
  let lastTickAt = 0

  function shut(): void {
    attempt += 1
    close?.()
    close = null
    sample = null
    stream = null
  }

  function fail(reason: CameraProblem): void {
    shut()
    problem = reason
    reopenAt = Date.now() + REOPEN_MS
  }

  async function reopen(): Promise<void> {
    shut()
    const mine = attempt
    reopenAt = null
    seenAt = Date.now()
    try {
      const opened = await open({
        onStream(next) {
          if (attempt === mine) stream = next
        },
        onSample(next) {
          if (attempt !== mine) return
          sample = next
          seenAt = Date.now()
          problem = null
        },
        onFailed(reason) {
          if (attempt === mine) fail(reason)
        },
      })
      // Trong lúc chờ camera mở đã tạm dừng, rời phòng hoặc thử lại lần khác.
      if (attempt === mine) close = opened
      else opened()
    } catch (error) {
      if (attempt === mine) fail(error instanceof CameraError ? error.problem : 'VISION_FAILED')
    }
  }

  /** Vừa cắm camera: thử ngay, không chờ hẹn. */
  const onDeviceChange = (): void => {
    if (problem !== null) void reopen()
  }

  return {
    start() {
      if (running) return
      running = true
      lastTickAt = Date.now()
      navigator.mediaDevices?.addEventListener?.('devicechange', onDeviceChange)
      void reopen()
    },

    stop() {
      if (!running) return
      running = false
      reopenAt = null
      navigator.mediaDevices?.removeEventListener?.('devicechange', onDeviceChange)
      shut()
    },

    tick() {
      if (!running) return
      const now = Date.now()
      if (now - lastTickAt > SLEEP_GAP_MS) seenAt = now
      lastTickAt = now
      if (reopenAt !== null) {
        if (now >= reopenAt) void reopen()
      } else if (now - seenAt > NO_FRAMES_MS) {
        fail('NO_FRAMES')
      }
    },

    async retry() {
      if (running) await reopen()
    },

    sample: () => sample,
    stream: () => stream,
    problem: () => problem,
  }
}
