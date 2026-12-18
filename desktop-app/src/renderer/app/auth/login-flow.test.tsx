import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { Providers } from '@/app/providers'
import { routes } from '@/app/routes'
import { session } from '@/lib/auth/session'
import { installFakeAuthBridge, removeFakeAuthBridge } from '@/test/fake-auth-bridge'

// SCR-01 (UC-AUTH-02): renderer gửi đăng nhập qua IPC, lấy hồ sơ bằng GET /me rồi vào trang chính.

const profile = {
  userId: 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa', email: 'lan@meetmate.local', fullName: 'Nguyễn Thị Lan',
  displayName: 'Lan', avatarUrl: null, roles: ['USER'], createdAt: '2026-12-13T02:00:00Z', version: 0,
}

function renderLogin() {
  const router = createMemoryRouter(routes, { initialEntries: ['/login'] })
  render(<Providers><RouterProvider router={router} /></Providers>)
  return router
}

beforeEach(() => {
  session.setAnonymous()
  vi.stubEnv('VITE_API_BASE_URL', 'http://gateway.test')
  vi.stubGlobal('fetch', async (url: URL) => {
    if (url.pathname === '/api/v1/me') return Response.json(profile)
    return Response.json([])
  })
})

afterEach(() => {
  vi.unstubAllGlobals()
  vi.unstubAllEnvs()
  removeFakeAuthBridge()
  session.setAnonymous()
})

it('đăng nhập qua main, lấy hồ sơ rồi vào danh sách nhóm', async () => {
  const user = userEvent.setup()
  const { bridge } = installFakeAuthBridge()
  const router = renderLogin()

  await user.type(await screen.findByLabelText('Email'), '  lan@meetmate.local ')
  await user.type(screen.getByLabelText('Mật khẩu'), 'Matkhau123')
  await user.click(screen.getByRole('button', { name: 'Đăng nhập' }))

  expect(await screen.findByText('Lan')).toBeInTheDocument()
  expect(bridge.login).toHaveBeenCalledWith({ email: 'lan@meetmate.local', password: 'Matkhau123', remember: true })
  expect(router.state.location.pathname).toBe('/teams')
})

it('bỏ chọn giữ đăng nhập thì main chỉ giữ phiên trong bộ nhớ (A2)', async () => {
  const user = userEvent.setup()
  const { bridge } = installFakeAuthBridge()
  bridge.login.mockResolvedValue({ ok: true, value: { accessToken: 'access-1', expiresIn: 300, persisted: false } })
  renderLogin()

  await user.type(await screen.findByLabelText('Email'), 'lan@meetmate.local')
  await user.type(screen.getByLabelText('Mật khẩu'), 'Matkhau123')
  await user.click(screen.getByRole('checkbox', { name: 'Giữ đăng nhập trên máy này' }))
  await user.click(screen.getByRole('button', { name: 'Đăng nhập' }))

  expect(await screen.findByText('Lan')).toBeInTheDocument()
  expect(bridge.login).toHaveBeenCalledWith(expect.objectContaining({ remember: false }))
  // Không chọn giữ đăng nhập thì không có cảnh báo E4.
  expect(screen.queryByText('Máy này không lưu được phiên đăng nhập.')).not.toBeInTheDocument()
})

it('máy không lưu được phiên thì vẫn vào app và báo cho người dùng (E4)', async () => {
  const user = userEvent.setup()
  const { bridge } = installFakeAuthBridge()
  bridge.login.mockResolvedValue({ ok: true, value: { accessToken: 'access-1', expiresIn: 300, persisted: false } })
  renderLogin()

  await user.type(await screen.findByLabelText('Email'), 'lan@meetmate.local')
  await user.type(screen.getByLabelText('Mật khẩu'), 'Matkhau123')
  await user.click(screen.getByRole('button', { name: 'Đăng nhập' }))

  expect(await screen.findByText('Máy này không lưu được phiên đăng nhập.')).toBeInTheDocument()
})

it('sai thông tin thì báo chung, không nói sai trường nào (E1)', async () => {
  const user = userEvent.setup()
  const { bridge } = installFakeAuthBridge()
  bridge.login.mockResolvedValue({ ok: false, error: { code: 'INVALID_CREDENTIALS', status: 401 } })
  const router = renderLogin()

  await user.type(await screen.findByLabelText('Email'), 'lan@meetmate.local')
  await user.type(screen.getByLabelText('Mật khẩu'), 'sai-mat-khau')
  await user.click(screen.getByRole('button', { name: 'Đăng nhập' }))

  expect(await screen.findByRole('alert')).toHaveTextContent('Email hoặc mật khẩu không đúng.')
  expect(router.state.location.pathname).toBe('/login')
})

it('bị khóa tạm thì nói thời gian chờ (E2)', async () => {
  const user = userEvent.setup()
  const { bridge } = installFakeAuthBridge()
  bridge.login.mockResolvedValue({
    ok: false, error: { code: 'ACCOUNT_TEMPORARILY_LOCKED', status: 423, retryAfterSeconds: 840 },
  })
  renderLogin()

  await user.type(await screen.findByLabelText('Email'), 'lan@meetmate.local')
  await user.type(screen.getByLabelText('Mật khẩu'), 'Matkhau123')
  await user.click(screen.getByRole('button', { name: 'Đăng nhập' }))

  expect(await screen.findByRole('alert')).toHaveTextContent('Thử lại sau 14 phút.')
})

it('kiểm dữ liệu trước khi gửi', async () => {
  const user = userEvent.setup()
  const { bridge } = installFakeAuthBridge()
  renderLogin()

  await user.type(await screen.findByLabelText('Email'), 'khong-phai-email')
  await user.click(screen.getByRole('button', { name: 'Đăng nhập' }))

  expect(await screen.findByText('Email không đúng định dạng.')).toBeInTheDocument()
  expect(screen.getByText('Nhập mật khẩu.')).toBeInTheDocument()
  expect(bridge.login).not.toHaveBeenCalled()
})
