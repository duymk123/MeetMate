import type { IStompSocket } from '@stomp/stompjs'

// Hub STOMP giả cho test renderer, theo phần Hub /ws/realtime của OpenAPI notification-service: CONNECT phải có
// `Authorization: Bearer <token hợp lệ>`, sai thì frame ERROR `UNAUTHORIZED` rồi đóng. Socket không tự mở: test gọi
// `open()` hoặc `fail()` để điều khiển mạng.

export interface StompFrame {
  command: string
  headers: Record<string, string>
  body: string
}

function parseFrames(text: string): StompFrame[] {
  return text
    .split('\0')
    .map((raw) => raw.replace(/^[\r\n]+/, ''))
    .filter((raw) => raw.length > 0)
    .map((raw) => {
      const split = raw.indexOf('\n\n')
      const head = split < 0 ? raw : raw.slice(0, split)
      const [command = '', ...lines] = head.split('\n')
      const headers: Record<string, string> = {}
      for (const line of lines) {
        const colon = line.indexOf(':')
        if (colon > 0 && !(line.slice(0, colon) in headers)) headers[line.slice(0, colon)] = line.slice(colon + 1)
      }
      return { command, headers, body: split < 0 ? '' : raw.slice(split + 2) }
    })
}

function serialize(command: string, headers: Record<string, string>, body = ''): string {
  const lines = Object.entries(headers).map(([key, value]) => `${key}:${value}`)
  return [command, ...lines, '', body].join('\n') + '\0'
}

export class FakeSocket implements IStompSocket {
  readyState = 0
  binaryType = 'arraybuffer'
  onopen: ((ev?: unknown) => unknown) | null = null
  onclose: ((ev?: unknown) => unknown) | null = null
  onerror: ((ev: unknown) => unknown) | null = null
  onmessage: ((ev: { data: string }) => unknown) | null = null
  readonly frames: StompFrame[] = []
  readonly subscriptions = new Map<string, string>()

  constructor(
    readonly url: string,
    private readonly broker: FakeStompBroker,
  ) {}

  /** Mạng thông: socket mở, client gửi CONNECT. */
  open(): void {
    this.readyState = 1
    this.onopen?.({})
  }

  /** Mạng đứt: socket đóng bất thường, trước hay sau khi mở đều được. */
  fail(): void {
    if (this.readyState === 3) return
    this.readyState = 3
    this.subscriptions.clear()
    this.onclose?.({ code: 1006, reason: '', wasClean: false })
  }

  send(data: string | ArrayBufferLike | Blob | ArrayBufferView): void {
    const text = typeof data === 'string' ? data : new TextDecoder().decode(data as ArrayBuffer)
    for (const frame of parseFrames(text)) {
      this.frames.push(frame)
      this.broker.handle(this, frame)
    }
  }

  close(): void {
    if (this.readyState >= 2) return
    this.readyState = 2
    queueMicrotask(() => {
      this.readyState = 3
      this.subscriptions.clear()
      this.onclose?.({ code: 1000, reason: '', wasClean: true })
    })
  }

  deliver(command: string, headers: Record<string, string>, body = ''): void {
    this.onmessage?.({ data: serialize(command, headers, body) })
  }
}

export class FakeStompBroker {
  readonly sockets: FakeSocket[] = []
  /** Token CONNECT được nhận. */
  validTokens = new Set<string>(['access-1'])
  private messageId = 0

  readonly factory = (url: string): IStompSocket => {
    const socket = new FakeSocket(url, this)
    this.sockets.push(socket)
    return socket
  }

  get last(): FakeSocket {
    const socket = this.sockets.at(-1)
    if (!socket) throw new Error('Chưa có socket nào')
    return socket
  }

  handle(socket: FakeSocket, frame: StompFrame): void {
    switch (frame.command) {
      case 'CONNECT': {
        const token = frame.headers.Authorization?.replace(/^Bearer /, '')
        if (!token || !this.validTokens.has(token)) {
          socket.deliver('ERROR', { message: 'UNAUTHORIZED' })
          socket.close()
          return
        }
        socket.deliver('CONNECTED', { version: '1.2', 'heart-beat': '0,0' })
        return
      }
      case 'SUBSCRIBE':
        socket.subscriptions.set(frame.headers.id ?? '', frame.headers.destination ?? '')
        return
      case 'UNSUBSCRIBE':
        socket.subscriptions.delete(frame.headers.id ?? '')
        return
      case 'DISCONNECT':
        if (frame.headers.receipt) socket.deliver('RECEIPT', { 'receipt-id': frame.headers.receipt })
        return
    }
  }

  /** Đẩy một message tới mọi socket đang đăng ký destination. */
  publish(destination: string, payload: unknown): void {
    const body = typeof payload === 'string' ? payload : JSON.stringify(payload)
    for (const socket of this.sockets) {
      if (socket.readyState !== 1) continue
      for (const [id, subscribed] of socket.subscriptions) {
        if (subscribed !== destination) continue
        this.messageId += 1
        socket.deliver(
          'MESSAGE',
          { destination, subscription: id, 'message-id': String(this.messageId), 'content-type': 'application/json' },
          body,
        )
      }
    }
  }

  /** Frame ERROR như notification-service gửi khi từ chối SUBSCRIBE. */
  reject(socket: FakeSocket, message: string): void {
    socket.deliver('ERROR', { message })
  }

  destinations(socket: FakeSocket = this.last): string[] {
    return [...socket.subscriptions.values()]
  }
}
