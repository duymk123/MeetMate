import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { afterEach, expect, it, vi } from 'vitest'
import { Providers } from '@/app/providers'
import { routes } from '@/app/routes'
import { session } from '@/lib/auth/session'
import type { AppCatalog } from '@/lib/api/focus'
import type { TeamFocusPolicy } from '@/lib/api/team-settings'
import type { TeamDetail } from '@/lib/api/teams'
import { signInAs, TEST_USERS } from '@/test/users'

afterEach(() => {
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
  vi.unstubAllEnvs()
  session.setAnonymous()
})

const CATALOG: AppCatalog = {
  catalogVersion: 3,
  items: [
    { itemKey: 'zoom', displayName: 'Zoom', category: 'MEETING', processNames: ['Zoom.exe'], windowTitleKeywords: [] },
    { itemKey: 'figma', displayName: 'Figma', category: 'WORK', processNames: ['Figma.exe'], windowTitleKeywords: [] },
    { itemKey: 'vscode', displayName: 'Visual Studio Code', category: 'WORK', processNames: ['Code.exe'], windowTitleKeywords: [] },
    { itemKey: 'zalo', displayName: 'Zalo', category: 'SOCIAL', processNames: ['Zalo.exe'], windowTitleKeywords: [] },
  ],
}

const DEFAULTS: TeamFocusPolicy = {
  focusEnabledByDefault: true, cameraAllowed: true, defaultLevel: 'MEDIUM', appExceptions: [], version: 0,
}

type Options = {
  role?: TeamDetail['myRole']
  policy?: TeamFocusPolicy
  catalog?: () => Response
  save?: (body: TeamFocusPolicy) => Response
}

// UC-TEAM-06 ở SCR-07, tab "Giám sát". Gateway giả theo OpenAPI team-service và focus-service.
function openSettings({ role = 'OWNER', policy = DEFAULTS, catalog, save }: Options = {}) {
  const user = userEvent.setup()
  const saved: TeamFocusPolicy[] = []
  const calls: string[] = []
  let current = policy
  const detail: TeamDetail = {
    teamId: 'group', name: 'Nhóm đồ án', timezone: 'Asia/Ho_Chi_Minh', ownerId: 'owner',
    myRole: role, memberCount: 2, memberLimit: 50, createdAt: '2026-12-14T00:00:00Z', version: 0,
  }
  vi.stubEnv('VITE_API_BASE_URL', 'http://gateway.test')
  vi.stubGlobal('fetch', async (url: URL, opts: RequestInit) => {
    const path = url.pathname
    calls.push((opts.method ?? 'GET') + ' ' + path)
    switch (path) {
      case '/api/v1/teams/group': return Response.json(detail)
      case '/api/v1/teams/group/members': return Response.json([])
      case '/api/v1/focus/app-catalog': return catalog ? catalog() : Response.json(CATALOG)
      case '/api/v1/teams/group/focus-policy': {
        if (opts.method !== 'PUT') return Response.json(current)
        const body = JSON.parse(String(opts.body)) as TeamFocusPolicy
        saved.push(body)
        if (save) return save(body)
        current = { ...body, version: body.version + 1 }
        return Response.json(current)
      }
      default: throw new Error('Yêu cầu ngoài hợp đồng: ' + path)
    }
  })
  signInAs(TEST_USERS.user)
  const router = createMemoryRouter(routes, { initialEntries: ['/teams/group/settings'] })
  render(<Providers><RouterProvider router={router} /></Providers>)
  return {
    user, saved, calls, router,
    /** Người khác vừa lưu bản khác trên server. */
    changeOnServer: (next: TeamFocusPolicy) => { current = next },
  }
}

it('SCR-06 có đường vào SCR-07 cho mọi thành viên', async () => {
  const user = userEvent.setup()
  const { router } = openSettings({ role: 'MEMBER' })
  await router.navigate('/teams/group')
  await user.click(await screen.findByRole('link', { name: 'Cài đặt nhóm' }))
  expect(router.state.location.pathname).toBe('/teams/group/settings')
  expect(await screen.findByRole('heading', { name: 'Cài đặt Nhóm đồ án' })).toBeInTheDocument()
})

it('trưởng nhóm đổi chính sách, chọn ngoại lệ rồi lưu kèm version', async () => {
  const { user, saved } = openSettings()
  expect(await screen.findByRole('tab', { name: 'Giám sát' })).toHaveAttribute('aria-selected', 'true')
  const save = await screen.findByRole('button', { name: 'Lưu' })
  expect(save).toBeDisabled()
  expect(await screen.findByRole('checkbox', { name: 'Figma' })).toBeInTheDocument()
  // Ứng dụng họp luôn hợp lệ nên không nằm trong danh sách chọn.
  expect(screen.queryByRole('checkbox', { name: 'Zoom' })).not.toBeInTheDocument()

  await user.click(screen.getByRole('switch', { name: 'Cho phép chủ trì bật camera' }))
  await user.click(screen.getByRole('radio', { name: 'Chặt' }))
  await user.click(screen.getByRole('checkbox', { name: 'Zalo' }))
  await user.click(screen.getByRole('checkbox', { name: 'Figma' }))
  expect(screen.getByText('Đã chọn 2/50')).toBeInTheDocument()
  await user.click(save)

  expect(await screen.findByText('Đã lưu. Thay đổi chỉ áp dụng cho cuộc họp tạo sau này.')).toBeInTheDocument()
  expect(saved).toEqual([{
    focusEnabledByDefault: true, cameraAllowed: false, defaultLevel: 'STRICT',
    appExceptions: ['figma', 'zalo'], version: 0,
  }])
  // Form dựng lại từ bản server trả về nên không còn gì chưa lưu.
  expect(await screen.findByRole('button', { name: 'Lưu' })).toBeDisabled()
  expect(screen.getByRole('switch', { name: 'Cho phép chủ trì bật camera' })).toHaveAttribute('aria-checked', 'false')
})

it('phó nhóm đổi được cài đặt, thư ký chỉ xem', async () => {
  const { router } = openSettings({ role: 'DEPUTY' })
  expect(await screen.findByRole('button', { name: 'Lưu' })).toBeInTheDocument()
  expect(screen.queryByText(/chế độ chỉ đọc/)).not.toBeInTheDocument()
  router.dispose()
  cleanup()
  openSettings({ role: 'SECRETARY' })
  expect(await screen.findByText(/chế độ chỉ đọc/)).toBeInTheDocument()
})

it('thành viên thường chỉ xem, không có nút lưu', async () => {
  const { calls } = openSettings({
    role: 'MEMBER', policy: { ...DEFAULTS, appExceptions: ['figma'], version: 4 },
  })
  expect(await screen.findByText('Chỉ trưởng nhóm và phó nhóm được đổi cài đặt. Bạn đang xem ở chế độ chỉ đọc.')).toBeInTheDocument()
  expect(await screen.findByRole('checkbox', { name: 'Figma' })).toBeChecked()
  expect(screen.getByRole('checkbox', { name: 'Figma' })).toBeDisabled()
  expect(screen.getByRole('switch', { name: 'Bật giám sát tập trung' })).toBeDisabled()
  expect(screen.getByRole('radio', { name: 'Vừa' })).toBeDisabled()
  expect(screen.queryByRole('button', { name: 'Lưu' })).not.toBeInTheDocument()
  expect(calls.filter(call => !call.startsWith('GET'))).toEqual([])
})

it('người khác vừa sửa thì báo lỗi và tải lại bản mới', async () => {
  const { user, calls, changeOnServer } = openSettings({
    save: () => Response.json({ code: 'CONCURRENT_UPDATE', message: 'x' }, { status: 409 }),
  })
  await user.click(await screen.findByRole('radio', { name: 'Nhẹ' }))
  changeOnServer({ ...DEFAULTS, cameraAllowed: false, version: 1 })
  await user.click(screen.getByRole('button', { name: 'Lưu' }))

  expect(await screen.findByText('Nhóm vừa thay đổi. Vui lòng thử lại.')).toBeInTheDocument()
  expect(await screen.findByRole('switch', { name: 'Cho phép chủ trì bật camera' })).toHaveAttribute('aria-checked', 'false')
  expect(screen.getByRole('radio', { name: 'Vừa' })).toBeChecked()
  expect(calls.filter(call => call === 'GET /api/v1/teams/group/focus-policy')).toHaveLength(2)
})

it('ngoại lệ đã bị gỡ khỏi danh mục thì báo trước và bỏ khi lưu', async () => {
  const { user, saved } = openSettings({ policy: { ...DEFAULTS, appExceptions: ['figma', 'old-chat'], version: 2 } })
  expect(await screen.findByRole('status')).toHaveTextContent('1 ứng dụng ngoại lệ không còn trong danh mục hệ thống')
  expect(screen.getByText('Đã chọn 1/50')).toBeInTheDocument()
  await user.click(screen.getByRole('button', { name: 'Lưu' }))
  await vi.waitFor(() => expect(saved.map(body => body.appExceptions)).toEqual([['figma']]))
  expect(await screen.findByRole('button', { name: 'Lưu' })).toBeDisabled()
  expect(screen.queryByText(/không còn trong danh mục hệ thống/)).not.toBeInTheDocument()
})

it('không tải được danh mục thì vẫn lưu được và giữ nguyên ngoại lệ đang có', async () => {
  let catalogUp = false
  const { user, saved } = openSettings({
    policy: { ...DEFAULTS, appExceptions: ['figma'], version: 5 },
    catalog: () => catalogUp ? Response.json(CATALOG) : Response.json({ code: 'SERVICE_UNAVAILABLE' }, { status: 503 }),
  })
  // Lỗi 503 được Providers thử lại một lần trước khi báo.
  const alert = await screen.findByRole('alert', {}, { timeout: 4000 })
  expect(alert).toHaveTextContent('Không tải được danh mục ứng dụng. Vui lòng thử lại.')
  await user.click(screen.getByRole('switch', { name: 'Bật giám sát tập trung' }))
  await user.click(screen.getByRole('button', { name: 'Lưu' }))
  await vi.waitFor(() => expect(saved).toEqual([
    { ...DEFAULTS, focusEnabledByDefault: false, appExceptions: ['figma'], version: 5 },
  ]))
  expect(await screen.findByRole('button', { name: 'Lưu' })).toBeDisabled()

  catalogUp = true
  await user.click(within(await screen.findByRole('alert')).getByRole('button', { name: 'Tải lại danh mục' }))
  expect(await screen.findByRole('checkbox', { name: 'Figma' })).toBeChecked()
})

it('đã chọn đủ 50 ngoại lệ thì khóa các ô chưa chọn', async () => {
  const many = Array.from({ length: 50 }, (_, index) => 'app-' + String(index).padStart(2, '0'))
  openSettings({
    policy: { ...DEFAULTS, appExceptions: many, version: 1 },
    catalog: () => Response.json({
      catalogVersion: 4,
      items: [...CATALOG.items, ...many.map(key => ({
        itemKey: key, displayName: 'Ứng dụng ' + key, category: 'OTHER', processNames: [], windowTitleKeywords: [],
      }))],
    }),
  })
  expect(await screen.findByText('Đã chọn 50/50')).toBeInTheDocument()
  expect(screen.getByRole('checkbox', { name: 'Figma' })).toBeDisabled()
  expect(screen.getByRole('checkbox', { name: 'Ứng dụng app-00' })).toBeEnabled()
})
