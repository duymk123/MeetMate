import { describe, expect, it } from 'vitest'
import { createFrameBuffer } from './audio-buffer'
import { AUDIO_HEADER_BYTES, decodeAudioFrame, encodeAudioFrame, type AudioFrame } from './audio-frame'

describe('encodeAudioFrame', () => {
  it('header 12 byte big-endian: seq uint32, capturedAtMs int64; PCM little-endian', () => {
    const data = encodeAudioFrame({ seq: 0x01020304, capturedAtMs: 0x0a0b0c0d0e, pcm: Int16Array.from([1, -2]) })
    expect(data.byteLength).toBe(AUDIO_HEADER_BYTES + 4)
    expect([...new Uint8Array(data)]).toEqual([
      0x01, 0x02, 0x03, 0x04, // seq
      0x00, 0x00, 0x00, 0x0a, 0x0b, 0x0c, 0x0d, 0x0e, // capturedAtMs
      0x01, 0x00, 0xfe, 0xff, // 1 và -2, little-endian
    ])
  })

  it('đọc lại đúng khung đã đóng gói', () => {
    const frame: AudioFrame = { seq: 4_000_000_000, capturedAtMs: 4 * 3600_000, pcm: Int16Array.from([32767, -32768, 0]) }
    const decoded = decodeAudioFrame(encodeAudioFrame(frame))
    expect(decoded.seq).toBe(frame.seq)
    expect(decoded.capturedAtMs).toBe(frame.capturedAtMs)
    expect([...decoded.pcm]).toEqual([...frame.pcm])
  })
})

const frame = (seq: number): AudioFrame => ({ seq, capturedAtMs: seq * 200, pcm: new Int16Array(1) })

describe('createFrameBuffer', () => {
  it('đầy thì bỏ khung cũ nhất và trả số khung bị bỏ (V09)', () => {
    const buffer = createFrameBuffer(3)
    expect([0, 1, 2].map((seq) => buffer.push(frame(seq)))).toEqual([0, 0, 0])
    expect(buffer.push(frame(3))).toBe(1)
    expect(buffer.after(-1).map((f) => f.seq)).toEqual([1, 2, 3])
  })

  it('ack bỏ mọi khung đến seq đó', () => {
    const buffer = createFrameBuffer(10)
    for (let seq = 0; seq < 5; seq++) buffer.push(frame(seq))
    buffer.ack(2)
    expect(buffer.after(-1).map((f) => f.seq)).toEqual([3, 4])
    buffer.ack(9)
    expect(buffer.size).toBe(0)
  })

  it('after trả khung chưa gửi theo thứ tự; dropFrom bỏ khung thu từ mốc tạm dừng', () => {
    const buffer = createFrameBuffer(10)
    for (let seq = 0; seq < 5; seq++) buffer.push(frame(seq))
    expect(buffer.after(2).map((f) => f.seq)).toEqual([3, 4])
    expect(buffer.dropFrom(600)).toBe(2)
    expect(buffer.after(-1).map((f) => f.seq)).toEqual([0, 1, 2])
    buffer.clear()
    expect(buffer.size).toBe(0)
  })
})
