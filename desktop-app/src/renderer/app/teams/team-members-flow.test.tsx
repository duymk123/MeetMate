import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { afterEach, expect, it, vi } from 'vitest'
import { Providers } from '@/app/providers'
import { routes } from '@/app/routes'
import { session } from '@/lib/auth/session'
import type { TeamDetail } from '@/lib/api/teams'
import type { TeamMember } from '@/lib/api/team-members'
import { signInAs, TEST_USERS } from '@/test/users'
import { confirmer } from '@/lib/confirmer'

afterEach(() => {
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
  vi.unstubAllEnvs()
  session.setAnonymous()
})

function openTeam(role: TeamDetail['myRole']) {
  const user = userEvent.setup()
  const path = '/api/v1/teams/group'
  const writes: string[] = []
  const detail: TeamDetail = {
    teamId: 'group', name: 'Nhóm đồ án', timezone: 'Asia/Ho_Chi_Minh', ownerId: 'owner',
    myRole: role, memberCount: 2, memberLimit: 50, createdAt: '2026-12-14T00:00:00Z', version: 0,
  }
  let roster: TeamMember[] = [
    { userId: 'owner', displayName: 'Nam', role: 'OWNER', joinedAt: detail.createdAt },
    { userId: 'member', displayName: 'Hà', role: 'MEMBER', joinedAt: detail.createdAt },
  ]
  vi.stubEnv('VITE_API_BASE_URL', 'http://gateway.test')
  vi.stubGlobal('fetch', async (url: URL, opts: RequestInit) => {
    if (url.pathname === path) return Response.json(detail)
    if (url.pathname === path + '/members') return Response.json(roster)
    // Khung app tải số thông báo chưa đọc của mọi người dùng đã đăng nhập.
    if (url.pathname === '/api/v1/notifications/unread-count') return Response.json({ unread: 0 })
    if (url.pathname === '/api/v1/meetings') return Response.json({ content: [], page: { number: 0, size: 10, totalElements: 0, totalPages: 0 } })
    writes.push(opts.method + ' ' + url.pathname)
    if (opts.method === 'DELETE' && url.pathname === path + '/members/member') {
      roster = roster.filter(member => member.userId !== 'member')
      detail.memberCount = 1
      return new Response(null, { status: 204 })
    }
    if (opts.method === 'POST' && url.pathname === path + '/ownership-transfer') {
      expect(JSON.parse(opts.body as string)).toEqual({ newOwnerId: 'member' })
      detail.ownerId = 'member'
      detail.myRole = 'MEMBER'
      detail.version++
      roster = roster.map(member => ({ ...member, role: member.userId === 'member' ? 'OWNER' : 'MEMBER' }))
      return Response.json(detail)
    }
    throw new Error('Yêu cầu ngoài hợp đồng: ' + url.pathname)
  })
  signInAs(TEST_USERS.user)
  const router = createMemoryRouter(routes, { initialEntries: ['/teams/group'] })
  render(<Providers><RouterProvider router={router} /></Providers>)
  return { user, writes }
}

it('thành viên xem danh sách và không thấy thao tác quản trị', async () => {
  openTeam('MEMBER')
  await screen.findByText('Hà')
  expect(screen.queryByRole('button', { name: /Xóa|Chuyển quyền/ })).not.toBeInTheDocument()
})

it('yêu cầu xác nhận và chỉ xóa sau khi trưởng nhóm đồng ý', async () => {
  const { user, writes } = openTeam('OWNER')
  const confirm = vi.spyOn(confirmer, 'ask').mockResolvedValueOnce(false).mockResolvedValueOnce(true)
  const remove = await screen.findByRole('button', { name: 'Xóa Hà khỏi nhóm' })
  expect(screen.queryByRole('button', { name: 'Xóa Nam khỏi nhóm' })).not.toBeInTheDocument()
  await user.click(remove)
  expect(writes).toEqual([])
  expect(confirm).toHaveBeenCalledWith(expect.stringContaining('mất quyền xem dữ liệu nhóm'), expect.anything())
  await user.click(remove)
  await waitFor(() => expect(screen.queryByText('Hà')).not.toBeInTheDocument())
  expect(await screen.findByText(/1\/50 thành viên/)).toBeInTheDocument()
  expect(writes).toEqual(['DELETE /api/v1/teams/group/members/member'])
})

it('chuyển quyền cập nhật vai trò và ẩn ngay các nút quản lý của chủ cũ', async () => {
  const { user, writes } = openTeam('OWNER')
  vi.spyOn(confirmer, 'ask').mockResolvedValue(true)
  await user.click(await screen.findByRole('button', { name: 'Chuyển quyền trưởng nhóm cho Hà' }))
  expect(await screen.findByText('Vai trò của bạn: Thành viên')).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: /Xóa|Chuyển quyền|Mời thành viên/ })).not.toBeInTheDocument()
  expect(writes).toEqual(['POST /api/v1/teams/group/ownership-transfer'])
})
