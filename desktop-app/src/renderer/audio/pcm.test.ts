import { describe, expect, it } from 'vitest'
import { createDownsampler, createFramer, FRAME_SAMPLES, floatToPcm16, levelToPercent, rmsLevel } from './pcm'

describe('floatToPcm16', () => {
  it('đổi float sang PCM 16 bit, cắt giá trị ngoài [-1, 1]', () => {
    expect([...floatToPcm16(Float32Array.from([0, 1, -1, 0.5, -0.5, 2, -3]))]).toEqual([
      0, 32767, -32768, 16384, -16384, 32767, -32768,
    ])
  })
})

describe('rmsLevel', () => {
  it('im lặng là 0, sóng vuông biên độ 0,5 là 0,5', () => {
    expect(rmsLevel(new Float32Array(100))).toBe(0)
    expect(rmsLevel(Float32Array.from({ length: 100 }, (_, i) => (i % 2 ? 0.5 : -0.5)))).toBeCloseTo(0.5)
    expect(rmsLevel(new Float32Array(0))).toBe(0)
  })
})

describe('levelToPercent', () => {
  it('im lặng là 0, -60 dBFS trở xuống là 0, 0 dBFS là 100, -30 dBFS ở giữa', () => {
    expect(levelToPercent(0)).toBe(0)
    expect(levelToPercent(Number.NaN)).toBe(0)
    expect(levelToPercent(0.0005)).toBe(0)
    expect(levelToPercent(1)).toBe(100)
    expect(levelToPercent(10 ** (-30 / 20))).toBe(50)
  })
})

describe('createFramer', () => {
  it('khung 200 ms ở 16 kHz là 3200 mẫu', () => {
    expect(FRAME_SAMPLES).toBe(3200)
  })

  it('gom các khối 128 mẫu thành khung đủ 3200 mẫu, đánh số liên tiếp', () => {
    const framer = createFramer()
    const frames = []
    for (let block = 0; block < 60; block++) {
      frames.push(...framer.push(new Float32Array(128).fill(block < 25 ? 0.25 : 0)))
    }
    // 60 x 128 = 7680 mẫu: đủ 2 khung, dư 1280 mẫu chờ khối sau.
    expect(frames.map((frame) => frame.index)).toEqual([0, 1])
    expect(frames.every((frame) => frame.samples.length === 3200)).toBe(true)
    expect(frames[0]?.samples[0]).toBe(Math.round(0.25 * 0x7fff))
    expect(frames[0]?.level).toBeCloseTo(0.25)
    expect(frames[1]?.level).toBe(0)
  })

  it('một khối lớn tách được nhiều khung', () => {
    const frames = createFramer(4).push(Float32Array.from([1, 2, 3, 4, 5, 6, 7, 8, 9].map((v) => v / 10)))
    expect(frames).toHaveLength(2)
    expect(frames[1]?.index).toBe(1)
  })
})

describe('createDownsampler', () => {
  it('48 kHz xuống 16 kHz: mỗi 3 mẫu thành 1, tính trung bình', () => {
    const down = createDownsampler(48_000)
    expect([...down.push(Float32Array.from([0.3, 0.3, 0.3, 0.6, 0.6, 0.6, 0.9]))].map((v) => +v.toFixed(3))).toEqual([
      0.3, 0.6,
    ])
    // Mẫu dư được tính vào khung sau.
    expect([...down.push(Float32Array.from([0.9, 0.9]))].map((v) => +v.toFixed(3))).toEqual([0.9])
  })

  it('44,1 kHz xuống 16 kHz giữ đúng số mẫu theo thời gian', () => {
    const down = createDownsampler(44_100)
    let produced = 0
    for (let i = 0; i < 1000; i++) produced += down.push(new Float32Array(128)).length
    expect(Math.abs(produced - (128_000 * 16_000) / 44_100)).toBeLessThanOrEqual(1)
  })

  it('cùng tần số thì giữ nguyên, không tăng tần số', () => {
    const input = Float32Array.from([0.1, 0.2])
    expect(createDownsampler(16_000).push(input)).toBe(input)
    expect(() => createDownsampler(8_000)).toThrow()
  })
})
