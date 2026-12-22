import { act, render } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { onTestFinished, vi } from 'vitest'
import { Providers } from '@/app/providers'
import { routes } from '@/app/routes'
import { session } from '@/lib/auth/session'
import type { SessionUser } from '@/types'
import { signInAs, TEST_USERS } from './users'

export type Call = { method: string; path: string; query: URLSearchParams; body: Record<string, unknown> | null; headers: Headers }

/** Lỗi theo ErrorResponse, trả về từ `respond`. */
export const failWith = (status: number, code: string, extra: object = {}) => Response.json({ code, ...extra }, { status })

/**
 * Mở cả app (route thật, AppLayout) ở `path` với người dùng đã đăng nhập và backend giả. `respond` trả dữ liệu JSON hoặc
 * Response; trả `undefined` nghĩa là app gọi thứ test không khai, request nhận 501 và nằm trong `unexpected`.
 */
export function openApp(path: string, respond: (call: Call) => unknown, user: SessionUser = TEST_USERS.user) {
  const calls: Call[] = []
  const unexpected: string[] = []
  vi.stubEnv('VITE_API_BASE_URL', 'http://gateway.test')
  vi.stubGlobal('fetch', async (url: URL, options: RequestInit = {}) => {
    const call: Call = {
      method: options.method ?? 'GET', path: url.pathname.replace('/api/v1', ''), query: url.searchParams,
      body: typeof options.body === 'string' ? JSON.parse(options.body) : null, headers: new Headers(options.headers),
    }
    calls.push(call)
    if (call.path === '/notifications/unread-count') return Response.json({ unread: 0 })
    const reply = respond(call)
    if (reply instanceof Response) return reply
    if (reply === undefined) {
      unexpected.push(call.method + ' ' + call.path)
      return failWith(501, 'INTERNAL_ERROR')
    }
    return reply === null ? new Response(null, { status: 204 }) : Response.json(reply)
  })
  signInAs(user)
  const router = createMemoryRouter(routes, { initialEntries: [path] })
  const view = render(<Providers><RouterProvider router={router} /></Providers>)
  onTestFinished(() => {
    view.unmount()
    act(() => session.setAnonymous())
    vi.unstubAllGlobals()
    vi.unstubAllEnvs()
  })
  return {
    router, unexpected, calls, user: userEvent.setup(),
    /** Các lời gọi của một phương thức và đường dẫn. */
    sent: (method: string, target: string) => calls.filter((call) => call.method === method && call.path === target),
  }
}

/** Trang theo PageMeta của hợp đồng. */
export const pageOf = <T,>(content: T[], extra: object = {}) =>
  ({ content, page: { size: 20, number: 0, totalElements: content.length, totalPages: 1, ...extra } })
