import { captureBridge } from '@/lib/desktop'
import { PCM_PROCESSOR, SAMPLE_RATE, type WorkletMessage } from './pcm'
import workletUrl from './pcm-worklet.ts?worker&url'

// Thu âm trên máy (sơ đồ "Thu âm" của desktop.md): mic qua getUserMedia có khử vọng, khử ồn; ở HOST_LOOPBACK thêm
// âm thanh hệ thống qua getDisplayMedia (main trả nguồn loopback, renderer bỏ track video ngay). AudioContext chạy ở
// 16 kHz để Chromium tự đổi tần số mẫu; AudioWorklet trộn về một kênh và cắt khung 200 ms. Audio chỉ ở trong bộ nhớ.

export type CaptureErrorCode =
  /** Windows hoặc người dùng chặn mic (UC-MEET-05 E5): hướng dẫn mở cài đặt quyền mic, người dùng vẫn vào phòng. */
  | 'MIC_PERMISSION_DENIED'
  /** Không có mic, hoặc mic đã chọn bị rút. */
  | 'MIC_NOT_FOUND'
  /** Mic đang bị ứng dụng khác giữ độc quyền hoặc lỗi thiết bị. */
  | 'MIC_UNAVAILABLE'
  /** HOST_LOOPBACK: không lấy được âm thanh hệ thống. */
  | 'LOOPBACK_UNAVAILABLE'
  /** Máy hoặc bản chạy không có Web Audio, AudioWorklet. */
  | 'AUDIO_UNAVAILABLE'

export class CaptureError extends Error {
  constructor(readonly code: CaptureErrorCode) {
    super(code)
    this.name = 'CaptureError'
  }
}

export interface CapturedFrame {
  /** 200 ms PCM 16 bit, 16 kHz, mono. */
  pcm: Int16Array
  /** Thời điểm thu mẫu đầu của khung, epoch ms theo đồng hồ máy (chưa hiệu chỉnh). */
  capturedAt: number
  level: number
}

export interface CaptureOptions {
  /** `deviceId` của mic đã chọn ở SCR-10; không có thì dùng mic mặc định của Windows. */
  deviceId?: string | null
  /** HOST_LOOPBACK: thêm âm thanh hệ thống. `meetingId` gửi cho main để mở lượt cho phép. */
  loopback?: { meetingId: string }
  onFrame?(frame: CapturedFrame): void
  /** Mức âm lượng 0 đến 1 (RMS), mỗi 50 ms. */
  onLevel?(level: number): void
  /** Mic bị rút hoặc Windows thu hồi quyền giữa chừng. */
  onEnded?(): void
}

export interface Capture {
  /** Tần số mẫu thật của AudioContext; khác 16000 thì worklet tự hạ mẫu. */
  readonly contextSampleRate: number
  stop(): Promise<void>
}

const MIC_CONSTRAINTS: MediaTrackConstraints = {
  echoCancellation: true,
  noiseSuppression: true,
  autoGainControl: true,
  channelCount: 1,
}

function micError(error: unknown): CaptureError {
  const name = error instanceof DOMException ? error.name : ''
  if (name === 'NotAllowedError' || name === 'SecurityError') return new CaptureError('MIC_PERMISSION_DENIED')
  if (name === 'NotFoundError' || name === 'OverconstrainedError') return new CaptureError('MIC_NOT_FOUND')
  return new CaptureError('MIC_UNAVAILABLE')
}

async function openMic(deviceId: string | null | undefined): Promise<MediaStream> {
  try {
    return await navigator.mediaDevices.getUserMedia({
      audio: deviceId ? { ...MIC_CONSTRAINTS, deviceId: { exact: deviceId } } : MIC_CONSTRAINTS,
      video: false,
    })
  } catch (error) {
    throw micError(error)
  }
}

async function openLoopback(meetingId: string): Promise<MediaStream> {
  const bridge = captureBridge()
  if (!bridge) throw new CaptureError('LOOPBACK_UNAVAILABLE')
  await bridge.allowLoopback({ meetingId })
  let stream: MediaStream
  try {
    // Chromium bắt getDisplayMedia phải xin video; main trả màn hình đầu tiên, ở đây bỏ ngay.
    stream = await navigator.mediaDevices.getDisplayMedia({ video: true, audio: true })
  } catch {
    throw new CaptureError('LOOPBACK_UNAVAILABLE')
  }
  for (const track of stream.getVideoTracks()) {
    track.stop()
    stream.removeTrack(track)
  }
  if (stream.getAudioTracks().length === 0) throw new CaptureError('LOOPBACK_UNAVAILABLE')
  return stream
}

/** Đồ thị audio: các nguồn cộng vào một AudioWorkletNode một kênh. Ném lỗi khi context không nhận được nguồn. */
async function buildGraph(context: AudioContext, streams: readonly MediaStream[]): Promise<AudioWorkletNode> {
  await context.audioWorklet.addModule(workletUrl)
  const node = new AudioWorkletNode(context, PCM_PROCESSOR, {
    numberOfInputs: 1,
    numberOfOutputs: 0,
    channelCount: 1,
    channelCountMode: 'explicit',
    channelInterpretation: 'speakers',
  })
  for (const stream of streams) context.createMediaStreamSource(stream).connect(node)
  return node
}

async function closeContext(context: AudioContext | null): Promise<void> {
  if (!context || context.state === 'closed') return
  await context.close().catch(() => undefined)
}

export async function openCapture(options: CaptureOptions): Promise<Capture> {
  if (!navigator.mediaDevices?.getUserMedia || typeof AudioWorkletNode === 'undefined') {
    throw new CaptureError('AUDIO_UNAVAILABLE')
  }
  const streams: MediaStream[] = []
  let context: AudioContext | null = null
  const stopStreams = (): void => {
    for (const stream of streams) for (const track of stream.getTracks()) track.stop()
  }

  try {
    const mic = await openMic(options.deviceId)
    streams.push(mic)
    if (options.loopback) streams.push(await openLoopback(options.loopback.meetingId))

    let node: AudioWorkletNode
    try {
      context = new AudioContext({ sampleRate: SAMPLE_RATE, latencyHint: 'interactive' })
      node = await buildGraph(context, streams)
    } catch {
      // Context 16 kHz không nhận nguồn ở tần số khác: dùng tần số mặc định, worklet tự hạ mẫu.
      await closeContext(context)
      context = new AudioContext({ latencyHint: 'interactive' })
      node = await buildGraph(context, streams)
    }

    const audio = context
    node.port.onmessage = (event: MessageEvent<WorkletMessage>) => {
      const message = event.data
      if (message.type === 'level') {
        options.onLevel?.(message.level)
        return
      }
      // currentTime của context đi cùng đồng hồ audio; đổi sang epoch ms ngay lúc nhận khung.
      const capturedAt = Date.now() - (audio.currentTime - message.startTime) * 1000
      options.onFrame?.({ pcm: new Int16Array(message.pcm), capturedAt, level: message.level })
    }
    for (const track of mic.getAudioTracks()) track.addEventListener('ended', () => options.onEnded?.())
    if (audio.state === 'suspended') await audio.resume()

    let stopped = false
    return {
      contextSampleRate: audio.sampleRate,
      async stop() {
        if (stopped) return
        stopped = true
        node.port.onmessage = null
        stopStreams()
        await closeContext(audio)
      },
    }
  } catch (error) {
    stopStreams()
    await closeContext(context)
    throw error instanceof CaptureError ? error : new CaptureError('AUDIO_UNAVAILABLE')
  }
}
