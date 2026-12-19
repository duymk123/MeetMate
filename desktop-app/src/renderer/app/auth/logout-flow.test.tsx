import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { Providers } from '@/app/providers'
import { routes } from '@/app/routes'
import { DEV_USERS } from '@/lib/auth/dev-users'
import { session } from '@/lib/auth/session'
import { initials } from '@/lib/initials'
import { installFakeAuthBridge, removeFakeAuthBridge } from '@/test/fake-auth-bridge'

// UC-AUTH-03: menu tài khoản ở đầu trang. Main xóa phiên và gọi /auth/desktop/logout; renderer về SCR-01.

beforeEach(() => {
  vi.stubEnv('VITE_API_BASE_URL', 'http://gateway.test')
  vi.stubGlobal('fetch', async () => Response.json([]))
})

afterEach(() => {
  vi.unstubAllGlobals()
  vi.unstubAllEnvs()
  removeFakeAuthBridge()
  session.setAnonymous()
})

it('đăng xuất từ menu tài khoản thì về SCR-01', async () => {
  const user = userEvent.setup()
  const { bridge } = installFakeAuthBridge()
  session.setAuthenticated(DEV_USERS.user)
  const router = createMemoryRouter(routes, { initialEntries: ['/teams'] })
  render(<Providers><RouterProvider router={router} /></Providers>)

  await user.click(await screen.findByRole('button', { name: 'Tài khoản ' + DEV_USERS.user.displayName }))
  expect(screen.getByText(DEV_USERS.user.email)).toBeInTheDocument()
  await user.click(screen.getByRole('menuitem', { name: 'Đăng xuất' }))

  expect(await screen.findByRole('heading', { name: 'Đăng nhập' })).toBeInTheDocument()
  expect(bridge.logout).toHaveBeenCalledTimes(1)
  expect(session.get().status).toBe('anonymous')
})

it('mất mạng khi đăng xuất vẫn xóa phiên trên máy (E1)', async () => {
  const user = userEvent.setup()
  const { bridge } = installFakeAuthBridge()
  bridge.logout.mockRejectedValue(new Error('mất mạng'))
  session.setAuthenticated(DEV_USERS.user)
  const router = createMemoryRouter(routes, { initialEntries: ['/teams'] })
  render(<Providers><RouterProvider router={router} /></Providers>)

  await user.click(await screen.findByRole('button', { name: 'Tài khoản ' + DEV_USERS.user.displayName }))
  await user.click(screen.getByRole('menuitem', { name: 'Đăng xuất' }))

  expect(await screen.findByRole('heading', { name: 'Đăng nhập' })).toBeInTheDocument()
  expect(session.get().status).toBe('anonymous')
})

it('ô ảnh đại diện dùng chữ cái đầu của tên gọi', () => {
  expect(initials('Lan')).toBe('L')
  expect(initials('  Trần Văn minh ')).toBe('M')
  expect(initials('')).toBe('')
})
