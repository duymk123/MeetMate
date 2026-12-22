import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { afterEach, expect, it, vi } from 'vitest'
import { Providers } from '@/app/providers'
import { routes } from '@/app/routes'
import { session } from '@/lib/auth/session'
import { signInAs, TEST_USERS } from '@/test/users'

afterEach(() => {
  vi.unstubAllGlobals()
  vi.unstubAllEnvs()
  session.setAnonymous()
})

it('giữ khóa tạo nhóm khi thử lại và mở chi tiết từ nhóm trả về', async () => {
  const user = userEvent.setup()
  const id = 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb'
  const detail = {
    teamId: id, name: 'Nhóm thử', myRole: 'OWNER', memberCount: 1, memberLimit: 50,
    timezone: 'Asia/Ho_Chi_Minh', ownerId: TEST_USERS.user.userId, version: 0, createdAt: '2026-12-14T08:00:00Z',
  }
  const keys: string[] = []
  const requests: URL[] = []
  vi.stubEnv('VITE_API_BASE_URL', 'http://gateway.test')
  vi.stubGlobal('fetch', async (url: URL, options: RequestInit) => {
    // Khung app tải số thông báo chưa đọc của mọi người dùng đã đăng nhập.
    if (url.pathname === '/api/v1/notifications/unread-count') return Response.json({ unread: 0 })
    if (url.pathname === '/api/v1/meetings') return Response.json({ content: [], page: { number: 0, size: 10, totalElements: 0, totalPages: 0 } })
    requests.push(url)
    if (url.pathname === '/api/v1/team-invitations/me') return Response.json([])
    if (url.pathname === '/api/v1/teams/' + id + '/members') return Response.json([])
    if (options.method !== 'POST') return Response.json(keys.length >= 2 ? [detail] : [])
    keys.push(new Headers(options.headers).get('Idempotency-Key') ?? '')
    expect(JSON.parse(options.body as string)).toEqual({ name: detail.name, timezone: detail.timezone })
    if (keys.length === 1) return new Response(null, { status: 503 })
    return Response.json(detail, { status: 200 })
  })
  signInAs(TEST_USERS.user)
  const router = createMemoryRouter(routes, { initialEntries: ['/teams'] })
  render(<Providers><RouterProvider router={router} /></Providers>)
  expect(await screen.findByText('Bạn chưa tham gia nhóm nào.')).toBeInTheDocument()
  await user.click(screen.getByRole('button', { name: 'Tạo nhóm' }))
  await user.type(screen.getByLabelText('Tên nhóm'), detail.name)
  await user.click(screen.getByRole('button', { name: /^Tạo$/ }))
  expect(await screen.findByRole('alert')).toHaveTextContent('Không thể kết nối')
  await user.click(screen.getByRole('button', { name: /^Tạo$/ }))
  expect(await screen.findByRole('heading', { name: detail.name })).toBeInTheDocument()
  expect(router.state.location.pathname).toBe('/teams/' + id)
  expect(keys[0]).toMatch(/^[0-9a-f-]{36}$/)
  expect(keys[1]).toBe(keys[0])
  expect(requests.every(url => ['/api/v1/teams', '/api/v1/team-invitations/me', '/api/v1/teams/' + id + '/members']
    .includes(url.pathname))).toBe(true)
})
