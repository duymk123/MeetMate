import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, it, vi } from 'vitest'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { Providers } from '@/app/providers'
import { routes } from '@/app/routes'
import { confirmer } from '@/lib/confirmer'
import { session } from '@/lib/auth/session'
import { signInAs, TEST_USERS } from '@/test/users'

afterEach(() => {
  session.setAnonymous()
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
  vi.unstubAllEnvs()
})

function renderTeams() {
  const user = userEvent.setup()
  const router = createMemoryRouter(routes, { initialEntries: ['/teams'] })
  const detail = { teamId: 'group', name: 'Nhóm thiết kế', myRole: 'MEMBER', memberCount: 2, memberLimit: 50, timezone: 'UTC' }
  let invitations = [{ invitationId: 'inv', teamId: 'group', teamName: detail.name, invitedByName: 'Hà', expiresAt: '2026-12-21T00:00:00Z' }]
  const posted: string[] = []
  vi.stubEnv('VITE_API_BASE_URL', 'http://gateway.test')
  vi.stubGlobal('fetch', async (url: URL, options: RequestInit) => {
    const path = url.pathname
    if (options.method === 'POST') posted.push(path)
    switch (path) {
      case '/api/v1/team-invitations/me': return Response.json(invitations)
      case '/api/v1/team-invitations/inv/decline':
        invitations = []
        return new Response(null, { status: 204 })
      case '/api/v1/teams/join':
        if (JSON.parse(options.body as string).code !== 'ABCD2345') {
          return Response.json({ code: 'RATE_LIMITED', retryAfterSeconds: 45 }, { status: 429 })
        }
        return Response.json(detail)
      case '/api/v1/team-invitations/inv/accept': return Response.json(detail)
      case '/api/v1/teams': return Response.json([])
      case '/api/v1/teams/group/members': return Response.json([])
      default: throw new Error('Đường dẫn ngoài hợp đồng ' + path)
    }
  })
  signInAs(TEST_USERS.user)
  render(<Providers><RouterProvider router={router} /></Providers>)
  return { user, router, posted }
}

it('mở SCR-06 với vai trò thành viên sau khi chấp nhận ở SCR-05', async () => {
  const { user, router, posted } = renderTeams()
  await user.click(await screen.findByRole('button', { name: 'Chấp nhận' }))
  expect(await screen.findByRole('heading', { name: 'Nhóm thiết kế' })).toBeInTheDocument()
  expect(screen.getByText('Vai trò của bạn: Thành viên')).toBeInTheDocument()
  expect(router.state.location.pathname).toBe('/teams/group')
  expect(posted).toEqual(['/api/v1/team-invitations/inv/accept'])
})

it('từ chối xóa lời mời khỏi danh sách và ở lại SCR-05', async () => {
  const { user, router } = renderTeams()
  vi.spyOn(confirmer, 'ask').mockResolvedValue(true)
  await user.click(await screen.findByRole('button', { name: 'Từ chối' }))
  expect(await screen.findByText('Bạn chưa có lời mời đang chờ.')).toBeInTheDocument()
  expect(router.state.location.pathname).toBe('/teams')
})

it('nhập mã, hiển thị thời gian chờ khi bị giới hạn và mở đúng nhóm khi thành công', async () => {
  const { user, router } = renderTeams()
  const field = screen.getByLabelText('Mã mời nhóm')
  const join = screen.getByRole('button', { name: 'Tham gia bằng mã' })
  await user.type(field, '11111111')
  await user.click(join)
  expect(await screen.findByRole('alert')).toHaveTextContent('45 giây')
  await user.clear(field)
  await user.type(field, 'abcd2345')
  await user.click(join)
  await waitFor(() => expect(router.state.location.pathname).toBe('/teams/group'))
})
