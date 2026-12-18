import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { FakeStompBroker } from '@/test/fake-stomp'
import { createRealtime, type RealtimeOptions } from './realtime'

// Kết nối STOMP dùng chung với hub giả theo OpenAPI notification-service.

function setup(overrides: Partial<RealtimeOptions> = {}) {
  const broker = new FakeStompBroker()
  const getToken = vi.fn<RealtimeOptions['getToken']>(async () => 'access-1')
  const renewToken = vi.fn<RealtimeOptions['renewToken']>(async () => 'access-2')
  const warn = vi.fn<(message: string) => void>()
  const realtime = createRealtime({
    url: () => 'ws://gateway.test/ws/realtime',
    getToken,
    renewToken,
    webSocketFactory: broker.factory,
    warn,
    ...overrides,
  })
  return { broker, realtime, getToken, renewToken, warn }
}

const flush = () => vi.advanceTimersByTimeAsync(0)

async function connect(broker: FakeStompBroker) {
  await flush()
  broker.last.open()
  await flush()
}

beforeEach(() => {
  vi.useFakeTimers()
})

afterEach(() => {
  vi.useRealTimers()
})

describe('kết nối /ws/realtime', () => {
  it('CONNECT mang access token và heart-beat 10000,10000, rồi đăng ký các destination đã khai', async () => {
    const { broker, realtime } = setup()
    const received: unknown[] = []
    realtime.subscribe('/user/queue/notifications', (payload) => received.push(payload))
    realtime.start()
    await connect(broker)

    expect(broker.last.url).toBe('ws://gateway.test/ws/realtime')
    expect(broker.last.frames[0]).toMatchObject({
      command: 'CONNECT',
      headers: { Authorization: 'Bearer access-1', 'heart-beat': '10000,10000' },
    })
    expect(realtime.status.get()).toBe('connected')
    expect(broker.destinations()).toEqual(['/user/queue/notifications'])

    broker.publish('/user/queue/notifications', { notificationId: 'n-1' })
    expect(received).toEqual([{ notificationId: 'n-1' }])
  })

  it('gọi start nhiều lần chỉ mở một kết nối', async () => {
    const { broker, realtime } = setup()
    realtime.start()
    realtime.start()
    await connect(broker)
    realtime.start()
    await flush()
    expect(broker.sockets).toHaveLength(1)
  })

  it('message không phải JSON thì bỏ qua, cảnh báo không kèm nội dung', async () => {
    const { broker, realtime, warn } = setup()
    const onMessage = vi.fn()
    realtime.subscribe('/user/queue/notifications', onMessage)
    realtime.start()
    await connect(broker)

    broker.publish('/user/queue/notifications', 'khong-phai-json')
    expect(onMessage).not.toHaveBeenCalled()
    expect(warn).toHaveBeenCalledTimes(1)
    expect(JSON.stringify(warn.mock.calls)).not.toContain('khong-phai-json')
  })

  it('hủy đăng ký thì gửi UNSUBSCRIBE, không nhận message nữa', async () => {
    const { broker, realtime } = setup()
    const onMessage = vi.fn()
    realtime.start()
    await connect(broker)
    const unsubscribe = realtime.subscribe('/topic/meetings/m-1/state', onMessage)
    expect(broker.destinations()).toEqual(['/topic/meetings/m-1/state'])

    unsubscribe()
    broker.publish('/topic/meetings/m-1/state', { kind: 'STATUS_CHANGED' })
    expect(broker.last.frames.map((frame) => frame.command)).toContain('UNSUBSCRIBE')
    expect(broker.destinations()).toEqual([])
    expect(onMessage).not.toHaveBeenCalled()
  })

  it('không còn phiên thì không mở kết nối', async () => {
    const { broker, realtime } = setup({ getToken: async () => null })
    realtime.start()
    await flush()
    expect(broker.sockets).toHaveLength(0)
    expect(realtime.status.get()).toBe('idle')
  })
})

describe('nối lại', () => {
  it('mất mạng thì nối lại sau 1, 2, 4, 8, 16 rồi mỗi 30 giây', async () => {
    const { broker, realtime } = setup()
    realtime.start()
    await connect(broker)
    broker.last.fail()
    expect(realtime.status.get()).toBe('reconnecting')

    for (const delay of [1_000, 2_000, 4_000, 8_000, 16_000, 30_000, 30_000]) {
      const before = broker.sockets.length
      await vi.advanceTimersByTimeAsync(delay - 1)
      expect(broker.sockets).toHaveLength(before)
      await vi.advanceTimersByTimeAsync(1)
      expect(broker.sockets).toHaveLength(before + 1)
      broker.last.fail()
    }
  })

  it('nối lại được thì đăng ký lại mọi destination và gọi onResync để lấy lại trạng thái qua REST', async () => {
    const { broker, realtime } = setup()
    const onResync = vi.fn()
    const received: unknown[] = []
    realtime.start()
    await connect(broker)
    realtime.subscribe('/topic/meetings/m-1/state', (payload) => received.push(payload), { onResync })
    realtime.subscribe('/user/queue/notifications', () => undefined)
    // Đăng ký lúc đang kết nối: màn hình vừa gọi REST, chưa cần lấy lại.
    expect(onResync).not.toHaveBeenCalled()

    broker.last.fail()
    await vi.advanceTimersByTimeAsync(1_000)
    await connect(broker)

    expect(realtime.status.get()).toBe('connected')
    expect(broker.destinations()).toEqual(['/topic/meetings/m-1/state', '/user/queue/notifications'])
    expect(onResync).toHaveBeenCalledTimes(1)
    broker.publish('/topic/meetings/m-1/state', { kind: 'STATUS_CHANGED', status: 'LIVE' })
    expect(received).toEqual([{ kind: 'STATUS_CHANGED', status: 'LIVE' }])
  })

  it('nối lại được thì lần mất mạng sau lại chờ từ 1 giây', async () => {
    const { broker, realtime } = setup()
    realtime.start()
    await connect(broker)
    broker.last.fail()
    await vi.advanceTimersByTimeAsync(1_000)
    broker.last.fail()
    await vi.advanceTimersByTimeAsync(2_000)
    await connect(broker)

    broker.last.fail()
    const before = broker.sockets.length
    await vi.advanceTimersByTimeAsync(1_000)
    expect(broker.sockets).toHaveLength(before + 1)
  })

  it('main có token mới thì ngắt và CONNECT lại bằng token mới', async () => {
    const { broker, realtime, getToken } = setup()
    const onResync = vi.fn()
    realtime.subscribe('/user/queue/notifications', () => undefined, { onResync })
    realtime.start()
    await connect(broker)
    const first = broker.last
    broker.validTokens.add('access-2')
    getToken.mockResolvedValue('access-2')

    realtime.reconnect()
    await flush()
    expect(first.frames.at(-1)?.command).toBe('DISCONNECT')
    expect(first.readyState).toBe(3)
    await connect(broker)

    expect(broker.sockets).toHaveLength(2)
    expect(broker.last.frames[0]?.headers.Authorization).toBe('Bearer access-2')
    expect(broker.destinations()).toEqual(['/user/queue/notifications'])
    expect(realtime.status.get()).toBe('connected')
  })
})

describe('frame ERROR', () => {
  it('UNAUTHORIZED thì hỏi main token mới cho lần CONNECT sau', async () => {
    const { broker, realtime, renewToken } = setup({ getToken: async () => 'access-cu' })
    broker.validTokens.add('access-2')
    realtime.start()
    await connect(broker)
    expect(realtime.status.get()).toBe('reconnecting')

    await vi.advanceTimersByTimeAsync(1_000)
    await connect(broker)
    expect(renewToken).toHaveBeenCalledTimes(1)
    expect(broker.last.frames[0]?.headers.Authorization).toBe('Bearer access-2')
    expect(realtime.status.get()).toBe('connected')
  })

  it('FORBIDDEN thì bỏ các topic cuộc họp và báo màn hình, giữ hàng đợi thông báo', async () => {
    const { broker, realtime } = setup()
    const onError = vi.fn()
    realtime.subscribe('/user/queue/notifications', () => undefined)
    realtime.subscribe('/topic/meetings/m-1/transcript', () => undefined, { onError })
    realtime.start()
    await connect(broker)

    broker.reject(broker.last, 'FORBIDDEN')
    expect(onError).toHaveBeenCalledWith('FORBIDDEN')
    expect(broker.destinations()).toEqual(['/user/queue/notifications'])

    broker.last.fail()
    await vi.advanceTimersByTimeAsync(1_000)
    await connect(broker)
    expect(broker.destinations()).toEqual(['/user/queue/notifications'])
  })
})

describe('đăng xuất', () => {
  it('gửi DISCONNECT, bỏ mọi subscription, không nối lại', async () => {
    const { broker, realtime } = setup()
    realtime.subscribe('/user/queue/notifications', () => undefined)
    realtime.start()
    await connect(broker)

    await realtime.stop()
    expect(broker.last.frames.at(-1)?.command).toBe('DISCONNECT')
    expect(realtime.status.get()).toBe('idle')
    await vi.advanceTimersByTimeAsync(60_000)
    expect(broker.sockets).toHaveLength(1)

    // Tài khoản sau đăng nhập không nhận lại subscription của tài khoản trước.
    realtime.start()
    await connect(broker)
    expect(broker.destinations()).toEqual([])
  })
})
