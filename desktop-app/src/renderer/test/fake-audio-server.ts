import { decodeAudioFrame, type AudioFrame } from '@/lib/realtime/audio-frame'
import type { AudioSocket } from '@/lib/realtime/audio-stream'

// Server /ws/audio giả cho test renderer, theo giao thức trong OpenAPI ai-service. Socket không tự mở: test gọi
// `open()`, `ready()`, `ack()`, `serverClose()` để điều khiển server và mạng.

type Handler<E> = ((this: WebSocket, event: E) => unknown) | null

export class FakeAudioSocket implements AudioSocket {
  readyState: AudioSocket['readyState'] = 0
  binaryType: BinaryType = 'blob'
  onopen: Handler<Event> = null
  onmessage: Handler<MessageEvent> = null
  onclose: Handler<CloseEvent> = null
  onerror: Handler<Event> = null
  /** Frame text client gửi (auth, token), đã parse. */
  readonly texts: Record<string, unknown>[] = []
  /** Khung audio client gửi, đã đọc header. */
  readonly frames: AudioFrame[] = []
  closedWith: number | null = null

  constructor(readonly url: string) {}

  private get self(): WebSocket {
    return this as unknown as WebSocket
  }

  /** Mạng thông, handshake xong: client gửi frame auth. */
  open(): void {
    this.readyState = 1
    this.onopen?.call(this.self, new Event('open'))
  }

  /** Server xác minh xong (bước 2). */
  ready(lastAckSeq = -1, overrides: Record<string, unknown> = {}): void {
    this.reply({ type: 'ready', lastAckSeq, sampleRate: 16000, channels: 1, maxFrameMs: 200, ...overrides })
  }

  ack(seq: number): void {
    this.reply({ type: 'ack', seq })
  }

  reply(message: unknown): void {
    this.onmessage?.call(this.self, new MessageEvent('message', { data: JSON.stringify(message) }))
  }

  replyRaw(data: unknown): void {
    this.onmessage?.call(this.self, new MessageEvent('message', { data }))
  }

  /** Server đóng với mã của bảng mã đóng, hoặc 1006 khi mạng đứt. */
  serverClose(code: number, reason = ''): void {
    if (this.readyState === 3) return
    this.readyState = 3
    this.onclose?.call(this.self, new CloseEvent('close', { code, reason, wasClean: code !== 1006 }))
  }

  send(data: string | ArrayBufferLike | Blob | ArrayBufferView): void {
    if (this.readyState !== 1) throw new Error('Socket chưa mở')
    if (typeof data === 'string') {
      this.texts.push(JSON.parse(data) as Record<string, unknown>)
      return
    }
    if (!(data instanceof ArrayBuffer)) throw new Error('Khung audio phải là ArrayBuffer')
    this.frames.push(decodeAudioFrame(data))
  }

  close(code = 1000): void {
    if (this.readyState >= 2) return
    this.closedWith = code
    this.readyState = 3
  }
}

export class FakeAudioServer {
  readonly sockets: FakeAudioSocket[] = []

  readonly factory = (url: string): AudioSocket => {
    const socket = new FakeAudioSocket(url)
    this.sockets.push(socket)
    return socket
  }

  get last(): FakeAudioSocket {
    const socket = this.sockets.at(-1)
    if (!socket) throw new Error('Client chưa mở socket nào')
    return socket
  }
}
