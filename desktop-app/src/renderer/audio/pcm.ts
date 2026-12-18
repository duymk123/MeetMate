// Xử lý PCM cho luồng audio trực tiếp (mục "Thu âm" của desktop.md, giao thức /ws/audio của OpenAPI ai-service):
// 16 kHz, mono, PCM 16 bit, khung 200 ms. Hàm thuần, dùng trong AudioWorklet (pcm-worklet.ts) và trong test.

export const SAMPLE_RATE = 16_000
/** `maxFrameMs` trong frame `ready` của ai-service. */
export const FRAME_MS = 200
export const FRAME_SAMPLES = (SAMPLE_RATE * FRAME_MS) / 1000
/** Mức âm lượng cho thanh mức mic (SCR-10) cập nhật mỗi chừng này. */
export const LEVEL_MS = 50
export const LEVEL_SAMPLES = (SAMPLE_RATE * LEVEL_MS) / 1000

/** Tên AudioWorkletProcessor đăng ký trong pcm-worklet.ts. */
export const PCM_PROCESSOR = 'meetmate-pcm'

/** Message từ worklet về renderer. `startTime` là `currentTime` của AudioContext lúc thu mẫu đầu của khung. */
export type WorkletMessage =
  | { type: 'frame'; pcm: ArrayBuffer; startTime: number; level: number }
  | { type: 'level'; level: number }

/** Float [-1, 1] sang PCM 16 bit có dấu; giá trị ngoài khoảng bị cắt (mic cộng loopback có thể vượt 1). */
export function floatToPcm16(input: Float32Array): Int16Array {
  const output = new Int16Array(input.length)
  for (let i = 0; i < input.length; i++) {
    const sample = Math.max(-1, Math.min(1, input[i] ?? 0))
    output[i] = Math.round(sample < 0 ? sample * 0x8000 : sample * 0x7fff)
  }
  return output
}

/** Căn bậc hai trung bình bình phương, 0 đến 1. */
export function rmsLevel(samples: Float32Array): number {
  if (samples.length === 0) return 0
  let sum = 0
  for (const sample of samples) sum += sample * sample
  return Math.min(1, Math.sqrt(sum / samples.length))
}

/** RMS 0 đến 1 sang phần trăm theo thang dB: -60 dBFS là 0, 0 dBFS là 100, để tiếng nói thường ở khoảng giữa. */
export function levelToPercent(level: number): number {
  if (!(level > 0)) return 0
  const db = 20 * Math.log10(level)
  return Math.round(Math.max(0, Math.min(1, (db + 60) / 60)) * 100)
}

export interface PcmFrame {
  /** Số thứ tự khung kể từ lúc bắt đầu thu, để tính thời điểm thu. */
  index: number
  samples: Int16Array
  level: number
}

export interface Framer {
  /** Nhận mẫu 16 kHz, trả các khung đã đủ FRAME_SAMPLES. */
  push(input: Float32Array): PcmFrame[]
}

export function createFramer(frameSamples = FRAME_SAMPLES): Framer {
  const pending = new Float32Array(frameSamples)
  let filled = 0
  let index = 0
  return {
    push(input) {
      const frames: PcmFrame[] = []
      let offset = 0
      while (offset < input.length) {
        const take = Math.min(frameSamples - filled, input.length - offset)
        pending.set(input.subarray(offset, offset + take), filled)
        filled += take
        offset += take
        if (filled === frameSamples) {
          frames.push({ index, samples: floatToPcm16(pending), level: rmsLevel(pending) })
          index += 1
          filled = 0
        }
      }
      return frames
    },
  }
}

export interface Resampler {
  push(input: Float32Array): Float32Array
}

/**
 * Hạ tần số mẫu bằng trung bình theo cửa sổ (lọc thông thấp đơn giản rồi bỏ mẫu). Chỉ dùng khi AudioContext không
 * chạy được ở 16 kHz; bình thường Chromium tự đổi tần số mẫu của mic với chất lượng tốt hơn.
 */
export function createDownsampler(fromRate: number, toRate = SAMPLE_RATE): Resampler {
  if (fromRate === toRate) return { push: (input) => input }
  if (fromRate < toRate) throw new Error('Không hỗ trợ tăng tần số mẫu')
  const ratio = fromRate / toRate
  let boundary = ratio
  let position = 0
  let sum = 0
  let count = 0
  return {
    push(input) {
      const output: number[] = []
      for (const sample of input) {
        sum += sample
        count += 1
        position += 1
        if (position >= boundary) {
          output.push(sum / count)
          sum = 0
          count = 0
          boundary += ratio
        }
      }
      // Giữ số nhỏ để không mất độ chính xác sau nhiều giờ.
      const whole = Math.floor(position)
      position -= whole
      boundary -= whole
      return Float32Array.from(output)
    },
  }
}
