import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { Providers } from '@/app/providers'
import { routes } from '@/app/routes'
import type { UserProfileDto } from '@/lib/api/auth'
import { DEV_USERS } from '@/lib/auth/dev-users'
import { session } from '@/lib/auth/session'

// SCR-04 (UC-AUTH-05): sửa hồ sơ, đổi ảnh đại diện, đổi mật khẩu. Lưu xong thì đầu trang đổi theo.

type Reply = () => Response
let profile: UserProfileDto
let patchReplies: Reply[]
let avatarReplies: Reply[]
let passwordReplies: Reply[]
let requests: { method: string; path: string; body: unknown }[]

const problem = (code: string, status: number, extra: object = {}) => () =>
  Response.json({ code, message: code, timestamp: 't', path: 'p', ...extra }, { status })

function renderAt(path: string) {
  const router = createMemoryRouter(routes, { initialEntries: [path] })
  render(<Providers><RouterProvider router={router} /></Providers>)
  return router
}

function readBody(body: BodyInit | null | undefined): unknown {
  if (typeof body === 'string') return JSON.parse(body)
  if (body instanceof FormData) return Object.fromEntries(body.entries())
  return undefined
}

beforeEach(() => {
  profile = {
    userId: DEV_USERS.user.userId,
    email: DEV_USERS.user.email,
    fullName: 'Nguyễn Thị Hà',
    displayName: 'Hà',
    avatarUrl: null,
    roles: ['USER'],
    version: 3,
  }
  patchReplies = []
  avatarReplies = []
  passwordReplies = []
  requests = []
  session.setAuthenticated(DEV_USERS.user)
  vi.stubEnv('VITE_API_BASE_URL', 'http://gateway.test')
  vi.stubGlobal('fetch', async (url: URL, init?: RequestInit) => {
    const method = init?.method ?? 'GET'
    requests.push({ method, path: url.pathname, body: readBody(init?.body) })
    if (url.pathname === '/api/v1/me' && method === 'GET') return Response.json(profile)
    if (url.pathname === '/api/v1/me' && method === 'PATCH') {
      const patch = readBody(init?.body) as Partial<UserProfileDto>
      return (patchReplies.shift() ?? (() => Response.json({ ...profile, ...patch, version: profile.version + 1 })))()
    }
    if (url.pathname === '/api/v1/me/avatar') {
      return (avatarReplies.shift() ?? (() => Response.json({ ...profile, avatarUrl: 'http://minio.test/a.png', version: 4 })))()
    }
    if (url.pathname === '/api/v1/me/password') {
      return (passwordReplies.shift() ?? (() => new Response(null, { status: 204 })))()
    }
    return Response.json([])
  })
})

afterEach(() => {
  vi.unstubAllGlobals()
  vi.unstubAllEnvs()
  session.setAnonymous()
})

it('mở SCR-04 từ menu tài khoản, sửa tên hiển thị thì đầu trang đổi theo', async () => {
  const user = userEvent.setup()
  const router = renderAt('/teams')

  await user.click(await screen.findByRole('button', { name: 'Tài khoản ' + DEV_USERS.user.displayName }))
  await user.click(screen.getByRole('menuitem', { name: 'Hồ sơ' }))
  expect(router.state.location.pathname).toBe('/settings/profile')
  expect(await screen.findByRole('heading', { name: 'Hồ sơ cá nhân' })).toBeInTheDocument()
  expect(screen.getByLabelText('Email')).toHaveValue(DEV_USERS.user.email)
  expect(screen.getByLabelText('Email')).toBeDisabled()

  const displayName = screen.getByLabelText('Tên hiển thị')
  await user.clear(displayName)
  await user.type(displayName, 'Hà Nguyễn')
  await user.click(screen.getByRole('button', { name: 'Lưu' }))

  expect(await screen.findByText('Đã lưu hồ sơ.')).toBeInTheDocument()
  expect(requests).toContainEqual({
    method: 'PATCH',
    path: '/api/v1/me',
    body: { fullName: 'Nguyễn Thị Hà', displayName: 'Hà Nguyễn', version: 3 },
  })
  expect(screen.getByRole('button', { name: 'Tài khoản Hà Nguyễn' })).toBeInTheDocument()
})

it('tên hiển thị dưới 2 ký tự thì báo ngay, không gửi', async () => {
  const user = userEvent.setup()
  renderAt('/settings/profile')

  const displayName = await screen.findByLabelText('Tên hiển thị')
  await user.clear(displayName)
  await user.type(displayName, 'H')
  await user.click(screen.getByRole('button', { name: 'Lưu' }))

  expect(await screen.findByText('Tên hiển thị cần từ 2 đến 50 ký tự.')).toBeInTheDocument()
  expect(requests.some((request) => request.method === 'PATCH')).toBe(false)
})

it('hồ sơ bị sửa ở máy khác thì tải lại giá trị mới (E2, CONCURRENT_UPDATE)', async () => {
  const user = userEvent.setup()
  patchReplies.push(() => {
    profile = { ...profile, fullName: 'Nguyễn Thu Hà', version: 4 }
    return problem('CONCURRENT_UPDATE', 409)()
  })
  renderAt('/settings/profile')

  const displayName = await screen.findByLabelText('Tên hiển thị')
  await user.type(displayName, ' N')
  await user.click(screen.getByRole('button', { name: 'Lưu' }))

  expect(await screen.findByText('Hồ sơ vừa được sửa ở nơi khác. Đã tải lại, vui lòng sửa lại.')).toBeInTheDocument()
  expect(await screen.findByDisplayValue('Nguyễn Thu Hà')).toBeInTheDocument()
  expect(screen.getByLabelText('Tên hiển thị')).toHaveValue('Hà')
})

it('đổi ảnh đại diện: gửi multipart trường file, đầu trang hiện ảnh mới', async () => {
  const user = userEvent.setup()
  renderAt('/settings/profile')

  const file = new File([new Uint8Array([0x89, 0x50, 0x4e, 0x47])], 'avatar.png', { type: 'image/png' })
  await user.upload(await screen.findByLabelText('Chọn ảnh đại diện'), file)

  expect(await screen.findByText('Đã đổi ảnh đại diện.')).toBeInTheDocument()
  const upload = requests.find((request) => request.path === '/api/v1/me/avatar')
  expect(upload?.method).toBe('PUT')
  expect((upload?.body as { file: File }).file.name).toBe('avatar.png')
  expect(screen.getByRole('img', { name: 'Ảnh đại diện' })).toHaveAttribute('src', 'http://minio.test/a.png')
  const header = screen.getByRole('button', { name: 'Tài khoản Hà' })
  expect(header.querySelector('img')).toHaveAttribute('src', 'http://minio.test/a.png')
})

it('ảnh sai loại hoặc quá 2 MB thì báo ngay, không gửi (E1)', async () => {
  const user = userEvent.setup({ applyAccept: false })
  renderAt('/settings/profile')
  const input = await screen.findByLabelText('Chọn ảnh đại diện')

  await user.upload(input, new File(['gif'], 'avatar.gif', { type: 'image/gif' }))
  expect(await screen.findByText('Ảnh đại diện cần là file png hoặc jpg, tối đa 2 MB.')).toBeInTheDocument()

  await user.upload(input, new File([new Uint8Array(2 * 1024 * 1024 + 1)], 'big.png', { type: 'image/png' }))
  expect(screen.getByText('Ảnh đại diện cần là file png hoặc jpg, tối đa 2 MB.')).toBeInTheDocument()
  expect(requests.some((request) => request.path === '/api/v1/me/avatar')).toBe(false)
})

it('auth-service từ chối ảnh thì hiện lỗi INVALID_AVATAR', async () => {
  const user = userEvent.setup()
  avatarReplies.push(problem('INVALID_AVATAR', 400))
  renderAt('/settings/profile')

  const file = new File(['not a png'], 'fake.png', { type: 'image/png' })
  await user.upload(await screen.findByLabelText('Chọn ảnh đại diện'), file)

  expect(await screen.findByText('Ảnh đại diện cần là file png hoặc jpg, tối đa 2 MB.')).toBeInTheDocument()
})

async function fillPasswords(user: ReturnType<typeof userEvent.setup>, current: string, next: string) {
  await user.type(await screen.findByLabelText('Mật khẩu hiện tại'), current)
  await user.type(screen.getByLabelText('Mật khẩu mới'), next)
  await user.type(screen.getByLabelText('Nhập lại mật khẩu mới'), next)
  await user.click(screen.getByRole('button', { name: 'Đổi mật khẩu' }))
}

it('đổi mật khẩu thành công thì xóa form và báo các phiên khác đã đăng xuất (A1)', async () => {
  const user = userEvent.setup()
  renderAt('/settings/profile')

  await fillPasswords(user, 'Matkhaucu1', 'Matkhaumoi2')

  expect(await screen.findByText('Đã đổi mật khẩu. Các phiên đăng nhập trên máy khác đã bị đăng xuất.')).toBeInTheDocument()
  expect(requests).toContainEqual({
    method: 'POST',
    path: '/api/v1/me/password',
    body: { currentPassword: 'Matkhaucu1', newPassword: 'Matkhaumoi2' },
  })
  expect(screen.getByLabelText('Mật khẩu hiện tại')).toHaveValue('')
  expect(session.get().status).toBe('authenticated')
})

it('sai mật khẩu hiện tại thì báo ở ô mật khẩu hiện tại (E3)', async () => {
  const user = userEvent.setup()
  passwordReplies.push(problem('INVALID_CREDENTIALS', 401))
  renderAt('/settings/profile')

  await fillPasswords(user, 'Saimatkhau1', 'Matkhaumoi2')

  const field = screen.getByLabelText('Mật khẩu hiện tại').closest('div') as HTMLElement
  expect(await within(field).findByText('Mật khẩu hiện tại không đúng.')).toBeInTheDocument()
  expect(session.get().status).toBe('authenticated')
})

it('mật khẩu mới yếu thì báo ở ô mật khẩu mới, trước và sau khi gửi', async () => {
  const user = userEvent.setup()
  renderAt('/settings/profile')

  await fillPasswords(user, 'Matkhaucu1', 'chiconchu')
  expect(await screen.findByText('Mật khẩu cần có cả chữ và số.')).toBeInTheDocument()
  expect(requests.some((request) => request.path === '/api/v1/me/password')).toBe(false)

  passwordReplies.push(problem('WEAK_PASSWORD', 400))
  await user.clear(screen.getByLabelText('Mật khẩu mới'))
  await user.type(screen.getByLabelText('Mật khẩu mới'), 'ha@meetmate1')
  await user.clear(screen.getByLabelText('Nhập lại mật khẩu mới'))
  await user.type(screen.getByLabelText('Nhập lại mật khẩu mới'), 'ha@meetmate1')
  await user.click(screen.getByRole('button', { name: 'Đổi mật khẩu' }))

  const field = screen.getByLabelText('Mật khẩu mới').closest('div') as HTMLElement
  expect(await within(field).findByText('Mật khẩu cần từ 8 ký tự, có cả chữ và số, và không trùng email.'))
    .toBeInTheDocument()
})
