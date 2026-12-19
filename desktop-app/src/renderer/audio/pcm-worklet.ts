import { createDownsampler, createFramer, FRAME_MS, LEVEL_SAMPLES, PCM_PROCESSOR, rmsLevel, type WorkletMessage } from './pcm'

// AudioWorklet của luồng audio trực tiếp (sơ đồ "Thu âm" của desktop.md). Chạy trên luồng audio, nhận mic (và
// loopback ở HOST_LOOPBACK) đã trộn về một kênh bởi AudioWorkletNode (`channelCount: 1`), đổi sang 16 kHz nếu
// AudioContext chưa ở 16 kHz, cắt khung 200 ms PCM 16 bit và gửi về renderer. Không gửi audio đi đâu khác.
// Nạp bằng `audioWorklet.addModule` (capture.ts), Vite gói file này thành một script riêng. Không import file này
// từ code renderer: `registerProcessor` chỉ có trong AudioWorkletGlobalScope.

declare const sampleRate: number
declare const currentTime: number
declare abstract class AudioWorkletProcessor {
  readonly port: MessagePort
  abstract process(inputs: Float32Array[][]): boolean
}
declare function registerProcessor(name: string, processor: new () => AudioWorkletProcessor): void

class PcmProcessor extends AudioWorkletProcessor {
  private readonly resample = createDownsampler(sampleRate)
  private readonly framer = createFramer()
  private baseTime: number | null = null
  private levelBuffer = new Float32Array(LEVEL_SAMPLES)
  private levelFilled = 0

  process(inputs: Float32Array[][]): boolean {
    const channel = inputs[0]?.[0]
    if (!channel) return true
    this.baseTime ??= currentTime
    const samples = this.resample.push(channel)
    this.trackLevel(samples)
    for (const frame of this.framer.push(samples)) {
      const pcm = frame.samples.buffer as ArrayBuffer
      const message: WorkletMessage = {
        type: 'frame',
        pcm,
        startTime: this.baseTime + (frame.index * FRAME_MS) / 1000,
        level: frame.level,
      }
      this.port.postMessage(message, [pcm])
    }
    return true
  }

  /** Mức âm lượng mỗi 50 ms cho thanh mức mic, mượt hơn mức theo khung 200 ms. */
  private trackLevel(samples: Float32Array): void {
    let offset = 0
    while (offset < samples.length) {
      const take = Math.min(LEVEL_SAMPLES - this.levelFilled, samples.length - offset)
      this.levelBuffer.set(samples.subarray(offset, offset + take), this.levelFilled)
      this.levelFilled += take
      offset += take
      if (this.levelFilled === LEVEL_SAMPLES) {
        const message: WorkletMessage = { type: 'level', level: rmsLevel(this.levelBuffer) }
        this.port.postMessage(message)
        this.levelFilled = 0
      }
    }
  }
}

registerProcessor(PCM_PROCESSOR, PcmProcessor)
