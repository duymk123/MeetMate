import type { ReadableStore } from '@/lib/store'

// SpeechActivity (mục "S4" của focus-engine.md): người dùng có đang nói không, từ mức âm lượng của mic đã mở để thu âm.
// Không mở thêm mic, không giữ âm thanh. Ở HOST_LOOPBACK, ROOM mức âm lượng gồm cả tiếng người khác nên máy chủ trì
// thường được coi là đang nói. Mọi ngưỡng là giá trị khởi đầu, cần đo trên máy thật.

/** Nói liên tục từng này mới tính là nói: bỏ qua tiếng gõ phím, tiếng ho. */
const MIN_SPEECH_MS = 300
/** Chỗ trũng giữa hai âm tiết không làm đứt một câu. */
const MAX_DIP_MS = 150
/** Dưới mức này (RMS) luôn là im lặng, kể cả khi phòng rất yên. */
const MIN_LEVEL = 0.015
/** Tiếng nói phải lớn hơn tiếng nền bấy nhiêu lần. */
const OVER_NOISE = 3
const START_NOISE = 0.005
// Mỗi mẫu 50 ms. Nền hạ nhanh khi yên, dâng chậm khi ồn: quạt chạy liên tục thành nền, một câu nói dài thì không.
const NOISE_FALL = 0.05
const NOISE_RISE = 0.002

export interface SpeechActivity {
  /** Epoch ms theo đồng hồ máy; `null` khi chưa nghe thấy tiếng nói. */
  lastSpeechAt(): number | null
  stop(): void
}

export function watchSpeech(level: ReadableStore<number>, now: () => number = Date.now): SpeechActivity {
  let noise = START_NOISE
  let loudSince: number | null = null
  let lastLoudAt = 0
  let lastSpeechAt: number | null = null

  const stop = level.subscribe(() => {
    const value = level.get()
    const at = now()
    const loud = value > Math.max(MIN_LEVEL, noise * OVER_NOISE)
    noise += (value - noise) * (loud ? NOISE_RISE : NOISE_FALL)
    if (!loud) return
    if (loudSince === null || at - lastLoudAt > MAX_DIP_MS) loudSince = at
    lastLoudAt = at
    if (at - loudSince >= MIN_SPEECH_MS) lastSpeechAt = at
  })
  return { lastSpeechAt: () => lastSpeechAt, stop }
}
