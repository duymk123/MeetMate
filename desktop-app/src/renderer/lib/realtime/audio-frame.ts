// Khung nhị phân của /ws/audio (bước 3 giao thức trong OpenAPI ai-service): header 12 byte big-endian gồm `seq`
// uint32 và `capturedAtMs` int64 (mili giây từ `startedAt` của cuộc họp), sau đó là PCM 16 bit little-endian.

export const AUDIO_HEADER_BYTES = 12

export interface AudioFrame {
  seq: number
  capturedAtMs: number
  pcm: Int16Array
}

export function encodeAudioFrame(frame: AudioFrame): ArrayBuffer {
  const buffer = new ArrayBuffer(AUDIO_HEADER_BYTES + frame.pcm.length * 2)
  const view = new DataView(buffer)
  view.setUint32(0, frame.seq, false)
  view.setBigInt64(4, BigInt(Math.round(frame.capturedAtMs)), false)
  for (let i = 0; i < frame.pcm.length; i++) {
    view.setInt16(AUDIO_HEADER_BYTES + i * 2, frame.pcm[i] ?? 0, true)
  }
  return buffer
}

/** Đọc lại khung, cho test và server giả. */
export function decodeAudioFrame(data: ArrayBuffer): AudioFrame {
  const view = new DataView(data)
  const samples = (data.byteLength - AUDIO_HEADER_BYTES) / 2
  const pcm = new Int16Array(samples)
  for (let i = 0; i < samples; i++) pcm[i] = view.getInt16(AUDIO_HEADER_BYTES + i * 2, true)
  return { seq: view.getUint32(0, false), capturedAtMs: Number(view.getBigInt64(4, false)), pcm }
}
