import type { AudioFrame } from './audio-frame'

// Bộ đệm khung chưa được ack (dòng "Bộ đệm" mục "Thu âm" của desktop.md). C15 V09: tối đa 60 giây audio mỗi client,
// đầy thì bỏ khung cũ nhất (UC-TRANS-01 A1). Khung theo thứ tự `seq` tăng dần.

/** C15 V09: 60 giây, khung 200 ms. */
export const AUDIO_BUFFER_MS = 60_000

export interface FrameBuffer {
  /** Thêm khung mới nhất. Trả số khung cũ bị bỏ vì đầy. */
  push(frame: AudioFrame): number
  /** `ack` của server: mọi khung có `seq` đến số này đã được lưu. */
  ack(seq: number): void
  /** Tạm dừng họp (UC-MEET-07): bỏ khung thu từ mốc tạm dừng. Trả số khung bị bỏ. */
  dropFrom(capturedAtMs: number): number
  /** Khung chưa ack có `seq` lớn hơn số đã cho, theo thứ tự. */
  after(seq: number): AudioFrame[]
  clear(): void
  readonly size: number
}

export function createFrameBuffer(maxFrames: number): FrameBuffer {
  let frames: AudioFrame[] = []
  return {
    push(frame) {
      frames.push(frame)
      const overflow = frames.length - maxFrames
      if (overflow <= 0) return 0
      frames = frames.slice(overflow)
      return overflow
    },
    ack(seq) {
      const keep = frames.findIndex((frame) => frame.seq > seq)
      frames = keep < 0 ? [] : frames.slice(keep)
    },
    dropFrom(capturedAtMs) {
      const before = frames.length
      frames = frames.filter((frame) => frame.capturedAtMs < capturedAtMs)
      return before - frames.length
    },
    after(seq) {
      return frames.filter((frame) => frame.seq > seq)
    },
    clear() {
      frames = []
    },
    get size() {
      return frames.length
    },
  }
}
