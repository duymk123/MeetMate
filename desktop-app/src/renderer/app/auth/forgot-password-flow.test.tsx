import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { Providers } from '@/app/providers'
import { routes } from '@/app/routes'
import { session } from '@/lib/auth/session'

// SCR-03 (UC-AUTH-04): gửi mã, kiểm mã, đặt mật khẩu mới qua REST rồi về SCR-01.

type Reply = () => Response
let verifyReplies: Reply[]
let resetReplies: Reply[]
let requests: { path: string; body: unknown }[]

const problem = (code: string, status: number, extra: object = {}) => () =>
  Response.json({ code, message: code, timestamp: 't', path: 'p', ...extra }, { status })

function renderAt(path: string) {
  const router = createMemoryRouter(routes, { initialEntries: [path] })
  render(<Providers><RouterProvider router={router} /></Providers>)
  return router
}

async function reachPasswordStep(user: ReturnType<typeof userEvent.setup>) {
  await user.type(await screen.findByLabelText('Email'), 'ha@meetmate.local')
  await user.click(screen.getByRole('button', { name: 'Gửi mã' }))
  await user.type(await screen.findByLabelText('Mã xác minh'), '123456')
  await user.click(screen.getByRole('button', { name: 'Xác nhận' }))
  return screen.findByLabelText('Mật khẩu mới')
}

beforeEach(() => {
  session.setAnonymous()
  verifyReplies = []
  resetReplies = []
  requests = []
  vi.stubEnv('VITE_API_BASE_URL', 'http://gateway.test')
  vi.stubGlobal('fetch', async (url: URL, init?: RequestInit) => {
    const body: unknown = typeof init?.body === 'string' ? JSON.parse(init.body) : undefined
    requests.push({ path: url.pathname, body })
    if (url.pathname === '/api/v1/auth/password/forgot') {
      return Response.json({ expiresInSeconds: 300, resendAfterSeconds: 60 }, { status: 202 })
    }
    if (url.pathname === '/api/v1/auth/password/verify') {
      return (verifyReplies.shift() ?? (() => Response.json({ resetToken: 'r-1', expiresInSeconds: 900 })))()
    }
    if (url.pathname === '/api/v1/auth/password/reset') return (resetReplies.shift() ?? (() => new Response(null, { status: 204 })))()
    return Response.json([])
  })
})

afterEach(() => {
  vi.unstubAllGlobals()
  vi.unstubAllEnvs()
  session.setAnonymous()
})

it('từ SCR-01 sang SCR-03, đặt mật khẩu mới rồi quay về đăng nhập', async () => {
  const user = userEvent.setup()
  const router = renderAt('/login')

  await user.click(await screen.findByRole('link', { name: 'Quên mật khẩu?' }))
  expect(await screen.findByRole('heading', { name: 'Quên mật khẩu' })).toBeInTheDocument()
  await user.type(await reachPasswordStep(user), 'Matkhaumoi1')
  await user.type(screen.getByLabelText('Nhập lại mật khẩu mới'), 'Matkhaumoi1')
  await user.click(screen.getByRole('button', { name: 'Đặt mật khẩu mới' }))

  expect(await screen.findByText('Đã đặt mật khẩu mới. Hãy đăng nhập lại.')).toBeInTheDocument()
  expect(router.state.location.pathname).toBe('/login')
  expect(requests).toEqual([
    { path: '/api/v1/auth/password/forgot', body: { email: 'ha@meetmate.local' } },
    { path: '/api/v1/auth/password/verify', body: { email: 'ha@meetmate.local', otp: '123456' } },
    { path: '/api/v1/auth/password/reset', body: { resetToken: 'r-1', newPassword: 'Matkhaumoi1' } },
  ])
})

it('bước nhập mã không khẳng định email có tài khoản (BR-AUTH-05)', async () => {
  const user = userEvent.setup()
  verifyReplies.push(problem('OTP_INVALID', 400, { remainingAttempts: 4 }))
  renderAt('/forgot-password')

  await user.type(await screen.findByLabelText('Email'), 'khong-co@meetmate.local')
  await user.click(screen.getByRole('button', { name: 'Gửi mã' }))

  expect(await screen.findByText(/có tài khoản MeetMate, mã 6 chữ số đã được gửi/)).toBeInTheDocument()
  await user.type(screen.getByLabelText('Mã xác minh'), '000000')
  await user.click(screen.getByRole('button', { name: 'Xác nhận' }))
  expect(await screen.findByText('Mã không đúng. Bạn còn 4 lần thử.')).toBeInTheDocument()
})

it('mật khẩu mới yếu (E2) hiện ở ô mật khẩu; token hết hạn (E3) thì quay về bước nhập email', async () => {
  const user = userEvent.setup()
  resetReplies.push(problem('WEAK_PASSWORD', 400), problem('VERIFICATION_EXPIRED', 400))
  renderAt('/forgot-password')

  await user.type(await reachPasswordStep(user), 'Matkhaumoi1')
  await user.type(screen.getByLabelText('Nhập lại mật khẩu mới'), 'Matkhaumoi1')
  await user.click(screen.getByRole('button', { name: 'Đặt mật khẩu mới' }))
  expect(await screen.findByText('Mật khẩu cần từ 8 ký tự, có cả chữ và số, và không trùng email.')).toBeInTheDocument()

  await user.click(screen.getByRole('button', { name: 'Đặt mật khẩu mới' }))
  expect(await screen.findByText('Phiên đặt lại mật khẩu đã hết hạn. Vui lòng gửi mã mới.')).toBeInTheDocument()
  expect(screen.getByLabelText('Email')).toHaveValue('ha@meetmate.local')
})
