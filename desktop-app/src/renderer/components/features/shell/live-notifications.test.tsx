import { render, waitFor } from '@testing-library/react'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { Providers } from '@/app/providers'
import { routes } from '@/app/routes'
import { clearAccessToken, setAccessToken } from '@/lib/auth/access-token'
import { session } from '@/lib/auth/session'
import * as connection from '@/lib/realtime/connection'
import type { FakeStompBroker } from '@/test/fake-stomp'
import { installFakeAuthBridge, removeFakeAuthBridge } from '@/test/fake-auth-bridge'

// UC-NOTI-01 bước 2 đến 4 với hub STOMP giả (OpenAPI notification-service): số chưa đọc ở khay, thông báo Windows,
// lấy lại qua REST khi nối lại.

vi.mock('@/lib/realtime/connection', async () => {
  const { FakeStompBroker } = await import('@/test/fake-stomp')
  const { createRealtime } = await import('@/lib/realtime/realtime')
  const broker = new FakeStompBroker()
  const realtime = createRealtime({
    url: () => 'ws://gateway.test/ws/realtime',
    getToken: async () => 'access-1',
    renewToken: async () => 'access-1',
    webSocketFactory: broker.factory,
  })
  return { broker, realtime, bindRealtimeToSession: () => undefined }
})

const broker = (connection as unknown as { broker: FakeStompBroker }).broker
const { realtime } = connection
const ID = '0d6f2a1c-5b1e-4c2a-9f1e-2b7f6c0d9a11'
const user = { userId: 'u-1', email: 'ha@meetmate.local', displayName: 'Hà', avatarUrl: null, roles: ['USER' as const] }
const notification = {
  notificationId: ID,
  type: 'MINUTES_PUBLISHED',
  title: 'Biên bản đã phát hành',
  body: 'Họp tuần nhóm A',
  link: `meetmate://meetings/${ID}/minutes`,
  meetingId: ID,
  read: false,
  createdAt: '2026-12-19T08:00:00Z',
}

let unread: number
let osNotification: boolean
let requests: string[]
let fake: ReturnType<typeof installFakeAuthBridge>

async function openApp() {
  const router = createMemoryRouter(routes, { initialEntries: ['/teams'] })
  render(<Providers><RouterProvider router={router} /></Providers>)
  realtime.start()
  await waitFor(() => expect(broker.sockets.length).toBeGreaterThan(0))
  broker.last.open()
  await waitFor(() => expect(broker.destinations()).toEqual(['/user/queue/notifications']))
}

beforeEach(() => {
  unread = 2
  osNotification = true
  requests = []
  fake = installFakeAuthBridge()
  setAccessToken({ accessToken: 'access-1', expiresIn: 300 })
  session.setAuthenticated(user)
  vi.stubEnv('VITE_API_BASE_URL', 'http://gateway.test')
  vi.stubGlobal('fetch', async (url: URL) => {
    requests.push(url.pathname)
    if (url.pathname === '/api/v1/notifications/unread-count') return Response.json({ unread })
    if (url.pathname === '/api/v1/notifications/preferences') {
      return Response.json({ items: [{ type: 'MINUTES_PUBLISHED', email: true, osNotification }] })
    }
    return Response.json([])
  })
})

afterEach(async () => {
  await realtime.stop()
  broker.sockets.length = 0
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
  vi.unstubAllEnvs()
  removeFakeAuthBridge()
  clearAccessToken()
  session.setAnonymous()
})

it('có thông báo mới thì cộng số chưa đọc, đẩy lên khay và hiện thông báo Windows khi cửa sổ không được chọn', async () => {
  vi.spyOn(document, 'hasFocus').mockReturnValue(false)
  await openApp()
  await waitFor(() => expect(fake.tray.setUnread).toHaveBeenLastCalledWith({ count: 2 }))

  broker.publish('/user/queue/notifications', notification)

  await waitFor(() => expect(fake.tray.setUnread).toHaveBeenLastCalledWith({ count: 3 }))
  await waitFor(() =>
    expect(fake.notify.show).toHaveBeenCalledWith({
      notificationId: ID,
      title: 'Biên bản đã phát hành',
      body: 'Họp tuần nhóm A',
      deepLink: `meetmate://meetings/${ID}/minutes`,
    }),
  )
})

it('cửa sổ đang được chọn thì chỉ cộng số chưa đọc', async () => {
  vi.spyOn(document, 'hasFocus').mockReturnValue(true)
  await openApp()
  broker.publish('/user/queue/notifications', notification)
  await waitFor(() => expect(fake.tray.setUnread).toHaveBeenLastCalledWith({ count: 3 }))
  await new Promise((resolve) => setTimeout(resolve, 0))
  expect(fake.notify.show).not.toHaveBeenCalled()
  // Đang ở trong app thì không cần tải tùy chọn kênh nhận.
  expect(requests).not.toContain('/api/v1/notifications/preferences')
})

it('người dùng tắt thông báo Windows cho loại đó thì chỉ cộng số chưa đọc', async () => {
  vi.spyOn(document, 'hasFocus').mockReturnValue(false)
  osNotification = false
  await openApp()
  broker.publish('/user/queue/notifications', notification)
  await waitFor(() => expect(fake.tray.setUnread).toHaveBeenLastCalledWith({ count: 3 }))
  await waitFor(() => expect(requests).toContain('/api/v1/notifications/preferences'))
  await new Promise((resolve) => setTimeout(resolve, 0))
  expect(fake.notify.show).not.toHaveBeenCalled()
})

it('message sai dạng thì bỏ qua', async () => {
  vi.spyOn(document, 'hasFocus').mockReturnValue(false)
  await openApp()
  await waitFor(() => expect(fake.tray.setUnread).toHaveBeenLastCalledWith({ count: 2 }))
  broker.publish('/user/queue/notifications', { notificationId: ID })
  await new Promise((resolve) => setTimeout(resolve, 0))
  expect(fake.tray.setUnread).toHaveBeenLastCalledWith({ count: 2 })
  expect(fake.notify.show).not.toHaveBeenCalled()
})

it('nối lại STOMP thì lấy lại số chưa đọc qua REST (thông báo bị lỡ lúc mất kết nối)', async () => {
  await openApp()
  await waitFor(() => expect(fake.tray.setUnread).toHaveBeenLastCalledWith({ count: 2 }))
  const before = broker.sockets.length

  unread = 5
  realtime.reconnect()
  await waitFor(() => expect(broker.sockets.length).toBe(before + 1))
  broker.last.open()

  await waitFor(() => expect(fake.tray.setUnread).toHaveBeenLastCalledWith({ count: 5 }))
  expect(broker.destinations()).toEqual(['/user/queue/notifications'])
})
