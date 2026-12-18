import { render, screen, waitFor } from '@testing-library/react'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { Providers } from '@/app/providers'
import { routes } from '@/app/routes'
import { clearAccessToken, setAccessToken } from '@/lib/auth/access-token'
import { session } from '@/lib/auth/session'
import { listenForLinks } from '@/lib/deep-links'
import { installFakeAuthBridge, removeFakeAuthBridge } from '@/test/fake-auth-bridge'

// `link:open` từ main (deep link meetmate://, bấm thông báo Windows). Main đã kiểm link theo bảng của desktop.md.

const TEAM = '0d6f2a1c-5b1e-4c2a-9f1e-2b7f6c0d9a11'
const NOTIFICATION = '7a1d4b2e-3c5f-4e6a-8b9c-0d1e2f3a4b5c'
const user = { userId: 'u-1', email: 'ha@meetmate.local', displayName: 'Hà', avatarUrl: null, roles: ['USER' as const] }

let requests: { method: string; path: string }[]
let fake: ReturnType<typeof installFakeAuthBridge>
let stopListening: () => void

function renderAt(path: string) {
  const router = createMemoryRouter(routes, { initialEntries: [path] })
  render(<Providers><RouterProvider router={router} /></Providers>)
  return router
}

beforeEach(() => {
  requests = []
  fake = installFakeAuthBridge()
  stopListening = listenForLinks()
  vi.stubEnv('VITE_API_BASE_URL', 'http://gateway.test')
  vi.stubGlobal('fetch', async (url: URL, init?: RequestInit) => {
    requests.push({ method: init?.method ?? 'GET', path: url.pathname })
    if (url.pathname === '/api/v1/notifications/unread-count') return Response.json({ unread: 1 })
    if (url.pathname.endsWith('/read')) return new Response(null, { status: 204 })
    return Response.json([])
  })
})

afterEach(() => {
  stopListening()
  vi.unstubAllGlobals()
  vi.unstubAllEnvs()
  removeFakeAuthBridge()
  clearAccessToken()
  session.setAnonymous()
})

it('bấm thông báo Windows thì mở màn hình của link và đánh dấu đã đọc (UC-NOTI-01 bước 5)', async () => {
  setAccessToken({ accessToken: 'access-1', expiresIn: 300 })
  session.setAuthenticated(user)
  const router = renderAt('/teams')
  await waitFor(() => expect(requests).toContainEqual({ method: 'GET', path: '/api/v1/notifications/unread-count' }))
  const unreadBefore = requests.filter((request) => request.path === '/api/v1/notifications/unread-count').length

  fake.emitLinkOpen({ path: `/teams/${TEAM}`, notificationId: NOTIFICATION })

  await waitFor(() => expect(router.state.location.pathname).toBe(`/teams/${TEAM}`))
  await waitFor(() =>
    expect(requests).toContainEqual({ method: 'POST', path: `/api/v1/notifications/${NOTIFICATION}/read` }),
  )
  // Số chưa đọc được lấy lại sau khi đánh dấu.
  await waitFor(() =>
    expect(requests.filter((request) => request.path === '/api/v1/notifications/unread-count').length).toBeGreaterThan(
      unreadBefore,
    ),
  )
})

it('chưa đăng nhập thì về SCR-01, giữ đường dẫn để mở sau khi đăng nhập, không gọi API', async () => {
  session.setAnonymous()
  const router = renderAt('/login')
  expect(await screen.findByRole('heading', { name: 'Đăng nhập' })).toBeInTheDocument()

  fake.emitLinkOpen({ path: `/teams/${TEAM}`, notificationId: NOTIFICATION })

  await waitFor(() => expect(router.state.location.state).toEqual({ from: `/teams/${TEAM}` }))
  expect(router.state.location.pathname).toBe('/login')
  expect(requests).toEqual([])
})

it('link đến trước khi giao diện vẽ xong (mở app từ link) vẫn được mở', async () => {
  setAccessToken({ accessToken: 'access-1', expiresIn: 300 })
  session.setAuthenticated(user)
  fake.emitLinkOpen({ path: `/teams/${TEAM}` })

  const router = renderAt('/teams')

  await waitFor(() => expect(router.state.location.pathname).toBe(`/teams/${TEAM}`))
  expect(requests.some((request) => request.method === 'POST')).toBe(false)
})

it('đường dẫn không phải đường dẫn trong app thì bỏ qua', async () => {
  setAccessToken({ accessToken: 'access-1', expiresIn: 300 })
  session.setAuthenticated(user)
  const router = renderAt('/teams')
  await screen.findByRole('button', { name: 'Tài khoản Hà' })

  fake.emitLinkOpen({ path: '//evil.example/teams' })
  fake.emitLinkOpen({ path: 'https://evil.example' })

  await new Promise((resolve) => setTimeout(resolve, 0))
  expect(router.state.location.pathname).toBe('/teams')
})
