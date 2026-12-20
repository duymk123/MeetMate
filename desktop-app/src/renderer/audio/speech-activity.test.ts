import { expect, it } from 'vitest'
import { createStore } from '@/lib/store'
import { watchSpeech } from './speech-activity'

const FRAME_MS = 50

function setup() {
  const level = createStore(0)
  let clock = 0
  const speech = watchSpeech(level, () => clock)
  return {
    speech,
    /** Phát mức âm lượng trong `ms`; `value` nhận số thứ tự khung. */
    play(ms: number, value: (frame: number) => number) {
      for (let frame = 0; frame < ms / FRAME_MS; frame++) {
        clock += FRAME_MS
        // Mức thật luôn lệch nhau chút ít; store chỉ báo khi giá trị đổi.
        level.set(value(frame) + (frame % 2) * 1e-6)
      }
      return clock
    },
  }
}

it('nói từ 300 ms thì ghi lần nói gần nhất, chỗ trũng ngắn giữa hai âm tiết không làm đứt câu', () => {
  const { speech, play } = setup()
  play(2_000, () => 0.003)
  expect(speech.lastSpeechAt()).toBeNull()
  const spokenUntil = play(1_000, (frame) => (frame % 5 === 4 ? 0.004 : 0.1))
  expect(speech.lastSpeechAt()).toBe(spokenUntil - FRAME_MS)
  play(10_000, () => 0.003)
  expect(speech.lastSpeechAt()).toBe(spokenUntil - FRAME_MS)
})

it('tiếng động ngắn như gõ phím không phải là nói', () => {
  const { speech, play } = setup()
  play(20_000, (frame) => (frame % 10 === 0 ? 0.2 : 0.003))
  expect(speech.lastSpeechAt()).toBeNull()
})

it('tiếng quạt chạy liên tục thành tiếng nền, nói trên nền đó vẫn nhận ra', () => {
  const { speech, play } = setup()
  play(60_000, () => 0.04)
  const settled = speech.lastSpeechAt() ?? 0
  expect(settled).toBeLessThan(30_000)
  play(60_000, () => 0.04)
  expect(speech.lastSpeechAt() ?? 0).toBe(settled)
  const spokenUntil = play(1_000, () => 0.2)
  expect(speech.lastSpeechAt()).toBe(spokenUntil)
})

it('nói dài hai phút vẫn được nhận đến cuối', () => {
  const { speech, play } = setup()
  const spokenUntil = play(120_000, (frame) => (frame % 20 < 14 ? 0.1 : 0.004))
  expect(spokenUntil - (speech.lastSpeechAt() ?? 0)).toBeLessThanOrEqual(400)
})

it('stop thì thôi nghe', () => {
  const { speech, play } = setup()
  speech.stop()
  play(2_000, () => 0.2)
  expect(speech.lastSpeechAt()).toBeNull()
})
