import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { afterEach, expect, it, vi } from 'vitest'
import { Providers } from '@/app/providers'
import { routes } from '@/app/routes'
import { confirmer } from '@/lib/confirmer'
import { session } from '@/lib/auth/session'
import type { TeamDetail } from '@/lib/api/teams'
import { signInAs, TEST_USERS } from '@/test/users'

afterEach(() => {
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
  vi.unstubAllEnvs()
  session.setAnonymous()
})

// UC-TEAM-05: SCR-06 có nút "Rời nhóm"; rời xong thì về SCR-05.
function openTeam(role: TeamDetail['myRole'], leaveResponse?: () => Response) {
  const user = userEvent.setup()
  const writes: string[] = []
  let member = true
  const detail: TeamDetail = {
    teamId: 'group', name: 'Nhóm đồ án', timezone: 'Asia/Ho_Chi_Minh', ownerId: 'owner',
    myRole: role, memberCount: 2, memberLimit: 50, createdAt: '2026-12-14T00:00:00Z', version: 0,
  }
  vi.stubEnv('VITE_API_BASE_URL', 'http://gateway.test')
  vi.stubGlobal('fetch', async (url: URL, opts: RequestInit) => {
    const path = url.pathname
    if (opts.method && opts.method !== 'GET') writes.push(opts.method + ' ' + path)
    switch (path) {
      case '/api/v1/teams/group':
        return member ? Response.json(detail) : Response.json({ code: 'NOT_FOUND' }, { status: 404 })
      case '/api/v1/teams/group/members': return Response.json([])
      case '/api/v1/teams':
        return Response.json(member ? [{ teamId: 'group', name: detail.name, myRole: role, memberCount: 2 }] : [])
      case '/api/v1/team-invitations/me': return Response.json([])
      case '/api/v1/teams/group/leave':
        if (leaveResponse) return leaveResponse()
        member = false
        return new Response(null, { status: 204 })
      default: throw new Error('Yêu cầu ngoài hợp đồng: ' + path)
    }
  })
  signInAs(TEST_USERS.user)
  const router = createMemoryRouter(routes, { initialEntries: ['/teams/group'] })
  render(<Providers><RouterProvider router={router} /></Providers>)
  return { user, writes, router }
}

it('thành viên xác nhận rồi rời nhóm và quay về danh sách nhóm', async () => {
  const { user, writes, router } = openTeam('MEMBER')
  const confirm = vi.spyOn(confirmer, 'ask').mockResolvedValueOnce(false).mockResolvedValueOnce(true)
  const leave = await screen.findByRole('button', { name: 'Rời nhóm' })
  await user.click(leave)
  expect(writes).toEqual([])
  expect(confirm).toHaveBeenCalledWith(expect.stringContaining('mất quyền xem dữ liệu của nhóm'), expect.anything())
  expect(confirm).toHaveBeenCalledWith(expect.stringContaining('không còn người phụ trách'), expect.anything())
  await user.click(leave)
  expect(await screen.findByRole('heading', { name: 'Danh sách nhóm' })).toBeInTheDocument()
  expect(router.state.location.pathname).toBe('/teams')
  expect(await screen.findByText('Bạn chưa tham gia nhóm nào.')).toBeInTheDocument()
  expect(await screen.findByText('Bạn đã rời nhóm Nhóm đồ án.')).toBeInTheDocument()
  expect(writes).toEqual(['POST /api/v1/teams/group/leave'])
})

it('trưởng nhóm được nhắc chuyển quyền trước, không gửi yêu cầu', async () => {
  const { user, writes } = openTeam('OWNER')
  const confirm = vi.spyOn(confirmer, 'ask')
  await user.click(await screen.findByRole('button', { name: 'Rời nhóm' }))
  expect(await screen.findByRole('status')).toHaveTextContent('Hãy chuyển quyền trưởng nhóm cho một thành viên trước khi rời nhóm')
  expect(confirm).not.toHaveBeenCalled()
  expect(writes).toEqual([])
})

it('vai trò đổi trên server thì báo OWNER_CANNOT_LEAVE và ở lại SCR-06', async () => {
  const { user, router } = openTeam('MEMBER', () =>
    Response.json({ code: 'OWNER_CANNOT_LEAVE', message: 'x' }, { status: 409 }))
  vi.spyOn(confirmer, 'ask').mockResolvedValue(true)
  await user.click(await screen.findByRole('button', { name: 'Rời nhóm' }))
  expect(await screen.findByText(/Hãy chuyển quyền trưởng nhóm cho một thành viên/)).toBeInTheDocument()
  expect(router.state.location.pathname).toBe('/teams/group')
})
