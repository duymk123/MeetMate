import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { Providers } from '@/app/providers'
import { routes } from '@/app/routes'
import { session } from '@/lib/auth/session'
import { installFakeAuthBridge, removeFakeAuthBridge } from '@/test/fake-auth-bridge'

// SCR-02 (UC-AUTH-01): gửi và kiểm OTP qua REST, tạo tài khoản qua IPC auth:register rồi vào SCR-05.

const profile = {
  userId: 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb', email: 'ha@meetmate.local', fullName: 'Lê Thu Hà',
  displayName: 'Lê Thu Hà', avatarUrl: null, roles: ['USER'], createdAt: '2026-12-18T02:00:00Z', version: 0,
}

type Reply = () => Response
let otpReplies: Reply[]
let verifyReplies: Reply[]
let requests: { path: string; body: unknown }[]

const sent = (resendAfterSeconds = 60) => () => Response.json({ expiresInSeconds: 300, resendAfterSeconds }, { status: 202 })
const verified = () => Response.json({ verificationToken: 'v-1', expiresInSeconds: 900 })
const problem = (code: string, status: number, extra: object = {}) => () =>
  Response.json({ code, message: code, timestamp: 't', path: 'p', ...extra }, { status })

function renderAt(path: string) {
  const router = createMemoryRouter(routes, { initialEntries: [path] })
  render(<Providers><RouterProvider router={router} /></Providers>)
  return router
}

async function reachOtpStep(user: ReturnType<typeof userEvent.setup>, email = 'ha@meetmate.local') {
  await user.type(await screen.findByLabelText('Email'), email)
  await user.click(screen.getByRole('button', { name: 'Gửi mã' }))
  return screen.findByLabelText('Mã xác minh')
}

async function reachDetailsStep(user: ReturnType<typeof userEvent.setup>) {
  await user.type(await reachOtpStep(user), '123456')
  await user.click(screen.getByRole('button', { name: 'Xác nhận' }))
  return screen.findByLabelText('Họ tên')
}

async function fillDetails(user: ReturnType<typeof userEvent.setup>, password = 'Matkhau123', confirm = password) {
  await user.type(await reachDetailsStep(user), 'Lê Thu Hà')
  await user.type(screen.getByLabelText('Mật khẩu'), password)
  await user.type(screen.getByLabelText('Nhập lại mật khẩu'), confirm)
  await user.click(screen.getByRole('button', { name: 'Tạo tài khoản' }))
}

beforeEach(() => {
  session.setAnonymous()
  otpReplies = []
  verifyReplies = []
  requests = []
  vi.stubEnv('VITE_API_BASE_URL', 'http://gateway.test')
  vi.stubGlobal('fetch', async (url: URL, init?: RequestInit) => {
    const body: unknown = typeof init?.body === 'string' ? JSON.parse(init.body) : undefined
    requests.push({ path: url.pathname, body })
    if (url.pathname === '/api/v1/auth/register/otp') return (otpReplies.shift() ?? sent())()
    if (url.pathname === '/api/v1/auth/register/verify') return (verifyReplies.shift() ?? verified)()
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

it('từ SCR-01 sang SCR-02, xác minh email, tạo tài khoản qua main rồi vào danh sách nhóm', async () => {
  const user = userEvent.setup()
  const { bridge } = installFakeAuthBridge()
  const router = renderAt('/login')

  await user.click(await screen.findByRole('link', { name: 'Tạo tài khoản' }))
  expect(await screen.findByRole('heading', { name: 'Tạo tài khoản' })).toBeInTheDocument()
  await user.type(await reachOtpStep(user, '  ha@meetmate.local '), '123456')
  expect(screen.getByRole('button', { name: /Gửi lại sau \d+ giây/ })).toBeDisabled()
  await user.click(screen.getByRole('button', { name: 'Xác nhận' }))
  await user.type(await screen.findByLabelText('Họ tên'), 'Lê Thu Hà')
  await user.type(screen.getByLabelText('Mật khẩu'), 'Matkhau123')
  await user.type(screen.getByLabelText('Nhập lại mật khẩu'), 'Matkhau123')
  await user.click(screen.getByRole('button', { name: 'Tạo tài khoản' }))

  expect(await screen.findByText('Lê Thu Hà')).toBeInTheDocument()
  expect(router.state.location.pathname).toBe('/teams')
  expect(requests.filter((request) => request.path.startsWith('/api/v1/auth/'))).toEqual([
    { path: '/api/v1/auth/register/otp', body: { email: 'ha@meetmate.local' } },
    { path: '/api/v1/auth/register/verify', body: { email: 'ha@meetmate.local', otp: '123456' } },
  ])
  expect(bridge.register).toHaveBeenCalledWith({ verificationToken: 'v-1', fullName: 'Lê Thu Hà', password: 'Matkhau123' })
})

it('email đã có tài khoản thì gợi ý đăng nhập (E1)', async () => {
  const user = userEvent.setup()
  installFakeAuthBridge()
  otpReplies.push(problem('EMAIL_ALREADY_REGISTERED', 409))
  renderAt('/register')

  await user.type(await screen.findByLabelText('Email'), 'lan@meetmate.local')
  await user.click(screen.getByRole('button', { name: 'Gửi mã' }))

  expect(await screen.findByText(/Email này đã có tài khoản/)).toBeInTheDocument()
  expect(screen.getByRole('link', { name: 'Đăng nhập bằng email này' })).toHaveAttribute('href', '/login')
})

it('gửi quá giới hạn thì nêu thời gian chờ (E2)', async () => {
  const user = userEvent.setup()
  installFakeAuthBridge()
  otpReplies.push(problem('OTP_RATE_LIMITED', 429, { retryAfterSeconds: 600 }))
  renderAt('/register')

  await user.type(await screen.findByLabelText('Email'), 'ha@meetmate.local')
  await user.click(screen.getByRole('button', { name: 'Gửi mã' }))

  expect(await screen.findByText('Bạn đã yêu cầu mã quá nhiều lần. Thử lại sau 10 phút.')).toBeInTheDocument()
})

it('mã sai báo số lần còn lại; hết giờ chờ thì gửi lại được (A1); đổi email quay về bước 1 (A2)', async () => {
  const user = userEvent.setup()
  installFakeAuthBridge()
  otpReplies.push(sent(1))
  verifyReplies.push(problem('OTP_INVALID', 400, { remainingAttempts: 4 }))
  renderAt('/register')

  await user.type(await reachOtpStep(user), '000000')
  await user.click(screen.getByRole('button', { name: 'Xác nhận' }))
  expect(await screen.findByText('Mã không đúng. Bạn còn 4 lần thử.')).toBeInTheDocument()

  await user.click(await screen.findByRole('button', { name: 'Gửi lại' }, { timeout: 3_000 }))
  expect(await screen.findByText('Đã gửi mã mới.')).toBeInTheDocument()
  expect(requests.filter((request) => request.path === '/api/v1/auth/register/otp')).toHaveLength(2)

  await user.click(screen.getByRole('button', { name: 'Đổi email' }))
  expect(await screen.findByLabelText('Email')).toHaveValue('ha@meetmate.local')
})

it('kiểm mật khẩu theo V02 và hai ô khớp nhau trước khi gửi', async () => {
  const user = userEvent.setup()
  const { bridge } = installFakeAuthBridge()
  renderAt('/register')

  await fillDetails(user, 'matkhaudai', 'matkhaukhac')

  expect(await screen.findByText('Mật khẩu cần có cả chữ và số.')).toBeInTheDocument()
  expect(screen.getByText('Hai mật khẩu không khớp.')).toBeInTheDocument()
  expect(bridge.register).not.toHaveBeenCalled()
})

it('auth-service báo mật khẩu yếu thì hiện ở ô mật khẩu (E6)', async () => {
  const user = userEvent.setup()
  const { bridge } = installFakeAuthBridge()
  bridge.register.mockResolvedValue({ ok: false, error: { code: 'WEAK_PASSWORD', status: 400 } })
  renderAt('/register')

  await fillDetails(user)

  expect(await screen.findByText('Mật khẩu cần từ 8 ký tự, có cả chữ và số, và không trùng email.')).toBeInTheDocument()
  expect(screen.getByLabelText('Mật khẩu')).toHaveAttribute('aria-invalid', 'true')
})

it('phiên xác minh hết hạn thì quay về bước nhập email (E5)', async () => {
  const user = userEvent.setup()
  const { bridge } = installFakeAuthBridge()
  bridge.register.mockResolvedValue({ ok: false, error: { code: 'VERIFICATION_EXPIRED', status: 400 } })
  renderAt('/register')

  await fillDetails(user)

  expect(await screen.findByText(/Phiên xác minh email đã hết hạn/)).toBeInTheDocument()
  expect(screen.getByLabelText('Email')).toHaveValue('ha@meetmate.local')
  expect(screen.getByRole('button', { name: 'Gửi mã' })).toBeInTheDocument()
})
