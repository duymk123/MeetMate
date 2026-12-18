import { render, screen } from '@testing-library/react'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { beforeEach, describe, expect, it } from 'vitest'
import { routes } from '@/app/routes'
import { Providers } from '@/app/providers'
import { DEV_USERS } from '@/lib/auth/dev-users'
import { session } from '@/lib/auth/session'

function renderAt(path: string, state?: unknown) {
  const router = createMemoryRouter(routes, { initialEntries: [{ pathname: path, state }] })
  render(<Providers><RouterProvider router={router} /></Providers>)
  return router
}

beforeEach(() => {
  session.setAnonymous()
})

describe('route khi chưa đăng nhập', () => {
  it('mở màn hình cần đăng nhập thì về SCR-01 và nhớ đường dẫn', async () => {
    const router = renderAt('/teams')
    expect(await screen.findByRole('heading', { name: 'Đăng nhập' })).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/login')
    expect(router.state.location.state).toEqual({ from: '/teams' })
  })

  it('đường dẫn lạ hiện trang không tìm thấy', async () => {
    renderAt('/khong-co')
    expect(await screen.findByText('Không tìm thấy màn hình')).toBeInTheDocument()
  })
})

describe('route khi đã đăng nhập', () => {
  beforeEach(() => {
    session.setAuthenticated(DEV_USERS.user)
  })

  it('trang chính là SCR-05', async () => {
    const router = renderAt('/')
    expect(await screen.findByText('Danh sách nhóm')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/teams')
  })

  it('mở SCR-01 thì quay lại trang định mở trước khi đăng nhập', async () => {
    const router = renderAt('/login', { from: '/teams' })
    expect(await screen.findByText('Danh sách nhóm')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/teams')
  })

  it('không đi theo state.from trỏ ra ngoài app', async () => {
    const router = renderAt('/login', { from: '//evil.example/x' })
    expect(await screen.findByText('Danh sách nhóm')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/teams')
  })

  it('hiện tên người dùng ở đầu trang', async () => {
    renderAt('/teams')
    expect(await screen.findByText(DEV_USERS.user.displayName)).toBeInTheDocument()
  })
})
