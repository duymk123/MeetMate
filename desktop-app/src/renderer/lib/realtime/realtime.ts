import { Client, ReconnectionTimeMode, Versions, type IStompSocket, type StompSubscription } from '@stomp/stompjs'
import { createStore, type ReadableStore } from '@/lib/store'

// Kết nối STOMP dùng chung tới /ws/realtime (mục "Realtime" của desktop.md, phần Hub của OpenAPI notification-service).
// Message chỉ là gợi ý làm mới (DA-4): mất kết nối thì nối lại sau 1, 2, 4, 8, 16 rồi mỗi 30 giây; nối được thì đăng
// ký lại mọi destination và gọi `onResync` để màn hình lấy lại trạng thái qua REST. Không ghi frame ra log: CONNECT
// mang access token (C08), MESSAGE mang dữ liệu người dùng (P13).

export type RealtimeStatus = 'idle' | 'connecting' | 'connected' | 'reconnecting'

/** Server từ chối SUBSCRIBE (OpenAPI notification-service): subscription đã bị bỏ, không đăng ký lại. */
export type RealtimeError = 'FORBIDDEN'

export interface SubscribeOptions {
  /** Gọi mỗi lần destination được đăng ký sau khi nối (lại): màn hình gọi REST lấy trạng thái đúng. */
  onResync?(): void
  onError?(error: RealtimeError): void
}

export interface Realtime {
  /** Mở kết nối nếu chưa mở. Gọi lặp không sao. */
  start(): void
  /** Đăng xuất: gửi DISCONNECT, bỏ mọi subscription, không nối lại. */
  stop(): Promise<void>
  /** Có token mới: ngắt rồi CONNECT lại với token mới trước khi token cũ hết hạn. */
  reconnect(): void
  /** Payload là JSON server gửi, bên nhận tự kiểm dạng. Trả hàm hủy đăng ký. */
  subscribe(destination: string, onMessage: (payload: unknown) => void, options?: SubscribeOptions): () => void
  status: ReadableStore<RealtimeStatus>
}

export interface RealtimeOptions {
  /** Đọc lúc mở kết nối, để test và bản build lấy đúng VITE_WS_BASE_URL. */
  url(): string
  getToken(): Promise<string | null>
  /** Hỏi main token mới, dùng sau frame ERROR `UNAUTHORIZED`. */
  renewToken(): Promise<string | null>
  /** Test truyền WebSocket giả. */
  webSocketFactory?(url: string): IStompSocket
  warn?(message: string): void
}

interface Entry {
  destination: string
  onMessage(payload: unknown): void
  options: SubscribeOptions
  handle: StompSubscription | null
}

/** Chỉ các topic cuộc họp cần quyền theo meeting-service; `/user/queue/notifications` luôn được phép. */
const MEETING_TOPIC_PREFIX = '/topic/meetings/'

function defaultWebSocket(url: string): IStompSocket {
  return new WebSocket(url, Versions.default.protocolVersions())
}

export function createRealtime(options: RealtimeOptions): Realtime {
  const warn = options.warn ?? ((message: string) => console.warn(`[realtime] ${message}`))
  const openSocket = options.webSocketFactory ?? defaultWebSocket
  const status = createStore<RealtimeStatus>('idle')
  const entries = new Set<Entry>()
  let running = false
  let renewNext = false
  let lastToken: string | null = null

  const client = new Client({
    webSocketFactory: () => openSocket(options.url()),
    // Heart-beat 10000,10000 theo OpenAPI notification-service.
    heartbeatIncoming: 10_000,
    heartbeatOutgoing: 10_000,
    reconnectDelay: 1_000,
    maxReconnectDelay: 30_000,
    reconnectTimeMode: ReconnectionTimeMode.EXPONENTIAL,
    connectionTimeout: 10_000,
    debug: () => undefined,
  })

  function safely(callback: (() => void) | undefined): void {
    try {
      callback?.()
    } catch {
      warn('Lỗi trong hàm xử lý của subscription')
    }
  }

  function attach(entry: Entry): void {
    entry.handle = client.subscribe(entry.destination, (message) => {
      if (!entries.has(entry)) return
      let payload: unknown
      try {
        payload = JSON.parse(message.body)
      } catch {
        warn('Bỏ qua message không đọc được')
        return
      }
      safely(() => entry.onMessage(payload))
    })
  }

  function detach(entry: Entry): void {
    const handle = entry.handle
    entry.handle = null
    if (!handle || !client.connected) return
    try {
      handle.unsubscribe()
    } catch {
      // Kết nối vừa đóng: server đã bỏ subscription.
    }
  }

  // Lấy token trước mỗi lần CONNECT. Hàm này không được ném lỗi: stompjs sẽ dừng hẳn, không nối lại.
  client.beforeConnect = async () => {
    let token = lastToken
    try {
      token = renewNext ? await options.renewToken() : await options.getToken()
      renewNext = false
    } catch {
      // Main chưa làm mới được (mất mạng): thử với token cũ, lần sau hỏi lại main.
      renewNext = true
    }
    if (!running) return
    if (token === null) {
      // Không còn phiên: chờ đăng nhập lại.
      running = false
      status.set('idle')
      void client.deactivate()
      return
    }
    lastToken = token
    client.connectHeaders = { Authorization: `Bearer ${token}` }
  }

  client.onConnect = () => {
    status.set('connected')
    for (const entry of entries) {
      attach(entry)
      safely(entry.options.onResync)
    }
  }

  client.onWebSocketClose = () => {
    for (const entry of entries) entry.handle = null
    if (running) status.set('reconnecting')
  }

  client.onStompError = (frame) => {
    const code = frame.headers.message
    if (code === 'UNAUTHORIZED') {
      // Token bị từ chối: lần CONNECT sau hỏi main token mới.
      renewNext = true
      client.forceDisconnect()
      return
    }
    if (code === 'FORBIDDEN') {
      // Frame ERROR không nói subscription nào bị từ chối: bỏ mọi topic cuộc họp, màn hình vào lại phòng qua REST.
      for (const entry of [...entries]) {
        if (!entry.destination.startsWith(MEETING_TOPIC_PREFIX)) continue
        entries.delete(entry)
        detach(entry)
        safely(() => entry.options.onError?.('FORBIDDEN'))
      }
      return
    }
    warn('Server trả frame ERROR')
  }

  return {
    status,

    start() {
      if (running) return
      running = true
      renewNext = false
      status.set('connecting')
      client.activate()
    },

    async stop() {
      running = false
      entries.clear()
      lastToken = null
      renewNext = false
      status.set('idle')
      await client.deactivate()
    },

    reconnect() {
      if (!running) return
      void client.deactivate()
      client.activate()
    },

    subscribe(destination, onMessage, subscribeOptions = {}) {
      const entry: Entry = { destination, onMessage, options: subscribeOptions, handle: null }
      entries.add(entry)
      if (client.connected) attach(entry)
      return () => {
        if (!entries.delete(entry)) return
        detach(entry)
      }
    },
  }
}
