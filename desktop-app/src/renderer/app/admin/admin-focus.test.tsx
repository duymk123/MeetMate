import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { Providers } from '@/app/providers'
import { routes } from '@/app/routes'
import { confirmer } from '@/lib/confirmer'
import type { CatalogItemBody, FocusSettings, LevelThresholds } from '@/lib/api/admin-focus'
import { session } from '@/lib/auth/session'
import type { CatalogItem } from '@/lib/api/focus'
import { signInAs, TEST_USERS } from '@/test/users'

afterEach(() => {
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
  vi.unstubAllEnvs()
  session.setAnonymous()
})

const signals = (nudge: number, warn: number, idleNudge: number, idleWarn: number) => ({
  S1_OFF_MEETING_APP: { nudgeAfterSeconds: nudge, warnAfterSeconds: warn },
  S2_ABSENT: { nudgeAfterSeconds: nudge, warnAfterSeconds: warn },
  S3_NOT_LOOKING: { nudgeAfterSeconds: nudge, warnAfterSeconds: warn },
  S4_IDLE_SILENT: { nudgeAfterSeconds: idleNudge, warnAfterSeconds: idleWarn },
})

const V14: LevelThresholds = {
  LIGHT: signals(120, 240, 600, 600),
  MEDIUM: signals(60, 120, 300, 300),
  STRICT: signals(30, 60, 150, 150),
}

const SETTINGS: FocusSettings = { levels: V14, disputeWindowDays: 9, reviewWindowDays: 4, version: 3 }

const ITEMS: CatalogItem[] = [
  { itemKey: 'zoom', displayName: 'Zoom', category: 'MEETING', processNames: ['Zoom.exe'], windowTitleKeywords: [], system: true, version: 0 },
  { itemKey: 'google-meet', displayName: 'Google Meet', category: 'MEETING', processNames: [], windowTitleKeywords: ['Google Meet', 'Meet -'], system: true, version: 0 },
  { itemKey: 'figma', displayName: 'Figma', category: 'WORK', processNames: ['Figma.exe'], windowTitleKeywords: ['Figma'], system: false, version: 2 },
  { itemKey: 'youtube', displayName: 'YouTube', category: 'VIDEO', processNames: [], windowTitleKeywords: ['YouTube'], system: false, version: 0 },
]

type Handler = (body: unknown) => Response | undefined

/** focus-service theo OpenAPI, tag Admin. `override` trả Response thì dùng thay cách xử lý mặc định. */
function openAdmin({ role = 'admin', override = {} as Record<string, Handler> } = {}) {
  const user = userEvent.setup()
  const calls: { method: string; path: string; body?: unknown }[] = []
  let settings = SETTINGS
  let catalogVersion = 7
  let items = ITEMS.map(item => ({ ...item }))
  vi.stubEnv('VITE_API_BASE_URL', 'http://gateway.test')
  vi.stubGlobal('fetch', async (url: URL, opts: RequestInit) => {
    const method = opts.method ?? 'GET'
    const path = url.pathname
    const body: unknown = opts.body ? JSON.parse(String(opts.body)) : undefined
    calls.push({ method, path, body })
    const custom = override[method + ' ' + path]?.(body)
    if (custom) return custom
    if (path === '/api/v1/admin/focus/settings') {
      if (method === 'PUT') settings = { ...(body as FocusSettings), version: settings.version + 1, updatedBy: 'admin' }
      return Response.json(settings)
    }
    if (path === '/api/v1/admin/focus/app-catalog/items') {
      if (method === 'POST') {
        const created = { ...(body as CatalogItemBody), system: false, version: 0 }
        items = [...items, created]
        catalogVersion += 1
        return Response.json(created, { status: 201 })
      }
      return Response.json({ catalogVersion, items })
    }
    const key = decodeURIComponent(path.replace('/api/v1/admin/focus/app-catalog/items/', ''))
    if (method === 'PUT') {
      const updated = { ...(body as CatalogItemBody), system: items.find(item => item.itemKey === key)?.system, version: ((body as CatalogItemBody).version ?? 0) + 1 }
      items = items.map(item => (item.itemKey === key ? updated : item))
      catalogVersion += 1
      return Response.json(updated)
    }
    if (method === 'DELETE') {
      items = items.filter(item => item.itemKey !== key)
      catalogVersion += 1
      return new Response(null, { status: 204 })
    }
    if (path.startsWith('/api/v1/teams')) return Response.json({ content: [], page: { size: 20, number: 0, totalElements: 0, totalPages: 0 } })
    throw new Error('Yêu cầu ngoài hợp đồng: ' + method + ' ' + path)
  })
  signInAs(role === 'admin' ? TEST_USERS.admin : TEST_USERS.user)
  const router = createMemoryRouter(routes, { initialEntries: ['/admin'] })
  render(<Providers><RouterProvider router={router} /></Providers>)
  return {
    user, calls, router,
    /** Admin khác vừa lưu trên server. */
    changeOnServer: (next: FocusSettings) => { settings = next },
    changeItemsOnServer: (next: CatalogItem[]) => { items = next },
  }
}

const cell = (level: string, signal: string, what: 'nhắc sau' | 'cảnh báo thêm') =>
  screen.getByRole('spinbutton', { name: `Mức ${level}, ${signal}: ${what} (giây)` })

describe('SCR-19 chỉ dành cho ADMIN', () => {
  it('người dùng thường vào /admin thì về trang chính và không thấy mục Quản trị', async () => {
    const { router } = openAdmin({ role: 'user' })
    await waitFor(() => expect(router.state.location.pathname).toBe('/teams'))
    expect(screen.queryByRole('link', { name: 'Quản trị' })).not.toBeInTheDocument()
  })

  it('admin thấy mục Quản trị và tab Giám sát', async () => {
    openAdmin()
    expect(await screen.findByRole('link', { name: 'Quản trị' })).toHaveAttribute('href', '/admin')
    expect(await screen.findByRole('tab', { name: 'Giám sát' })).toHaveAttribute('aria-selected', 'true')
  })
})

describe('ngưỡng theo mức', () => {
  it('kiểm thứ tự ngay khi gõ, lưu kèm version và giữ nguyên hai hạn giải trình', async () => {
    const { user, calls } = openAdmin()
    await screen.findByRole('heading', { name: 'Ngưỡng theo mức' })
    const save = screen.getByRole('button', { name: 'Lưu ngưỡng' })
    expect(save).toBeDisabled()
    expect(screen.getAllByText('3 phút').length).toBeGreaterThan(0)

    const strictS1 = cell('Chặt', 'Dùng ứng dụng ngoài cuộc họp', 'nhắc sau')
    await user.clear(strictS1)
    await user.type(strictS1, '61')
    expect(screen.getByText('Nhắc sau của mức Chặt không được dài hơn mức Vừa (60 giây).')).toBeInTheDocument()
    expect(strictS1).toHaveAttribute('aria-invalid', 'true')
    expect(save).toBeDisabled()

    await user.clear(strictS1)
    await user.type(strictS1, '20')
    const lightS4 = cell('Nhẹ', 'Không tương tác', 'cảnh báo thêm')
    await user.clear(lightS4)
    await user.type(lightS4, '900')
    expect(screen.getByText('Chưa lưu')).toBeInTheDocument()
    expect(screen.getByText('25 phút')).toBeInTheDocument()
    await user.click(save)

    expect(await screen.findByText('Đã lưu. Ngưỡng mới áp dụng cho cuộc họp bắt đầu sau lúc lưu.')).toBeInTheDocument()
    const put = calls.find(call => call.method === 'PUT')
    expect(put?.body).toEqual({
      levels: {
        ...V14,
        LIGHT: { ...V14.LIGHT, S4_IDLE_SILENT: { nudgeAfterSeconds: 600, warnAfterSeconds: 900 } },
        STRICT: { ...V14.STRICT, S1_OFF_MEETING_APP: { nudgeAfterSeconds: 20, warnAfterSeconds: 60 } },
      },
      disputeWindowDays: 9, reviewWindowDays: 4, version: 3,
    })
    expect(screen.queryByText('Chưa lưu')).not.toBeInTheDocument()
    expect(cell('Chặt', 'Dùng ứng dụng ngoài cuộc họp', 'nhắc sau')).toHaveValue(20)
  })

  it('ô ngoài khoảng cho phép thì không lưu được, Hoàn tác trả về bản đã lưu', async () => {
    const { user } = openAdmin()
    await screen.findByRole('heading', { name: 'Ngưỡng theo mức' })
    const mediumS1 = cell('Vừa', 'Dùng ứng dụng ngoài cuộc họp', 'cảnh báo thêm')
    await user.clear(mediumS1)
    await user.type(mediumS1, '5')
    expect(screen.getByText('Nhập số giây từ 10 đến 1800.')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Lưu ngưỡng' })).toBeDisabled()
    await user.click(screen.getByRole('button', { name: 'Hoàn tác' }))
    expect(mediumS1).toHaveValue(120)
    expect(screen.queryByText('Nhập số giây từ 10 đến 1800.')).not.toBeInTheDocument()
  })

  it('tín hiệu camera được để cảnh báo thêm là 0: cảnh báo cùng lúc với nhắc', async () => {
    const { user } = openAdmin()
    await screen.findByRole('heading', { name: 'Ngưỡng theo mức' })
    const strictS3 = cell('Chặt', 'Không nhìn màn hình', 'cảnh báo thêm')
    await user.clear(strictS3)
    await user.type(strictS3, '0')
    expect(screen.queryByText(/^Nhập số giây/)).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Lưu ngưỡng' })).toBeEnabled()
  })

  it('admin khác vừa lưu thì tải lại bản mới', async () => {
    const { user, changeOnServer } = openAdmin({
      override: { 'PUT /api/v1/admin/focus/settings': () => Response.json({ code: 'CONCURRENT_UPDATE' }, { status: 409 }) },
    })
    await screen.findByRole('heading', { name: 'Ngưỡng theo mức' })
    changeOnServer({ ...SETTINGS, levels: { ...V14, MEDIUM: signals(90, 120, 300, 300) }, version: 4 })
    const strictS2 = cell('Chặt', 'Rời khỏi máy', 'nhắc sau')
    await user.clear(strictS2)
    await user.type(strictS2, '25')
    await user.click(screen.getByRole('button', { name: 'Lưu ngưỡng' }))
    expect(await screen.findByText('Cấu hình vừa được người khác đổi. Đã tải lại bản mới, hãy sửa lại.')).toBeInTheDocument()
    await waitFor(() => expect(cell('Vừa', 'Rời khỏi máy', 'nhắc sau')).toHaveValue(90))
    expect(cell('Chặt', 'Rời khỏi máy', 'nhắc sau')).toHaveValue(30)
  })

  it('không tải được thì báo lỗi và cho tải lại', async () => {
    let settingsUp = false
    const { user } = openAdmin({
      override: {
        'GET /api/v1/admin/focus/settings': () =>
          (settingsUp ? undefined : Response.json({ code: 'SERVICE_UNAVAILABLE' }, { status: 503 })),
      },
    })
    // Lỗi 5xx được thử lại một lần trước khi báo.
    const alert = await screen.findByRole('alert', {}, { timeout: 4000 })
    expect(alert).toHaveTextContent('Không tải được ngưỡng giám sát.')
    settingsUp = true
    await user.click(within(alert).getByRole('button', { name: 'Thử lại' }))
    expect(await screen.findByRole('heading', { name: 'Ngưỡng theo mức' })).toBeInTheDocument()
  })
})

describe('danh mục ứng dụng', () => {
  it('hiện mục theo nhóm, ứng dụng họp có sẵn không có nút xóa', async () => {
    openAdmin()
    const meeting = await screen.findByRole('region', { name: 'Ứng dụng họp' })
    expect(within(meeting).getByText('Luôn hợp lệ, không bao giờ tạo cảnh báo.')).toBeInTheDocument()
    expect(within(meeting).getAllByText('Hệ thống')).toHaveLength(2)
    expect(within(meeting).getByText('Từ khóa tiêu đề: “Google Meet”, “Meet -”')).toBeInTheDocument()
    expect(within(meeting).queryByRole('button', { name: /^Xóa/ })).not.toBeInTheDocument()
    expect(within(screen.getByRole('region', { name: 'Trò chơi' })).getByText('Chưa có ứng dụng nào.')).toBeInTheDocument()
    expect(screen.getByText(/^Phiên bản 7\./)).toBeInTheDocument()
  })

  it('không tải được danh mục thì báo lỗi, tải lại được; danh mục rỗng thì nói rõ', async () => {
    let catalogUp = false
    const { user } = openAdmin({
      override: {
        'GET /api/v1/admin/focus/app-catalog/items': () => (catalogUp
          ? Response.json({ catalogVersion: 1, items: [] })
          : Response.json({ code: 'SERVICE_UNAVAILABLE' }, { status: 503 })),
      },
    })
    const alert = await screen.findByRole('alert', {}, { timeout: 4000 })
    expect(alert).toHaveTextContent('Không tải được danh mục ứng dụng.')
    // Ngưỡng vẫn sửa được khi danh mục lỗi.
    expect(screen.getByRole('heading', { name: 'Ngưỡng theo mức' })).toBeInTheDocument()
    catalogUp = true
    await user.click(within(alert).getByRole('button', { name: 'Thử lại' }))
    expect(await screen.findByText('Danh mục chưa có ứng dụng nào.')).toBeInTheDocument()
    expect(screen.getAllByText('Chưa có ứng dụng nào.')).toHaveLength(6)
  })

  it('thêm mục: kiểm trên máy rồi gửi danh sách đã làm sạch', async () => {
    const { user, calls } = openAdmin()
    await user.click(await screen.findByRole('button', { name: 'Thêm ứng dụng' }))
    const form = screen.getByRole('form', { name: 'Thêm ứng dụng' })
    await user.click(within(form).getByRole('button', { name: 'Thêm' }))
    expect(within(form).getByText('Nhập tên hiển thị.')).toBeInTheDocument()
    expect(within(form).getByText('Chọn nhóm cho ứng dụng.')).toBeInTheDocument()
    expect(within(form).getByText('Nhập ít nhất một tên tiến trình hoặc một từ khóa tiêu đề.')).toBeInTheDocument()

    await user.type(within(form).getByLabelText('Khóa'), 'steam')
    await user.type(within(form).getByLabelText('Tên hiển thị'), ' Steam ')
    await user.click(within(form).getByRole('radio', { name: 'Trò chơi' }))
    await user.type(within(form).getByLabelText('Tên tiến trình'), 'steam.exe{enter}figma.EXE{enter}STEAM.exe')
    expect(within(form).getByText('“figma.EXE” đã có ở mục Figma.')).toBeInTheDocument()
    await user.clear(within(form).getByLabelText('Tên tiến trình'))
    await user.type(within(form).getByLabelText('Tên tiến trình'), 'steam.exe{enter}STEAM.exe{enter}')
    await user.click(within(form).getByRole('button', { name: 'Thêm' }))

    expect(await screen.findByText('Đã thêm Steam.')).toBeInTheDocument()
    expect(calls.find(call => call.method === 'POST')?.body).toEqual({
      itemKey: 'steam', displayName: 'Steam', category: 'GAME', processNames: ['steam.exe'], windowTitleKeywords: [],
    })
    const games = screen.getByRole('region', { name: 'Trò chơi' })
    expect(await within(games).findByText('Steam')).toBeInTheDocument()
    expect(screen.queryByRole('form', { name: 'Thêm ứng dụng' })).not.toBeInTheDocument()
    expect(await screen.findByText(/^Phiên bản 8\./)).toBeInTheDocument()
  })

  it('khóa đã có trên server thì báo ở ô khóa', async () => {
    const { user } = openAdmin({
      override: {
        'POST /api/v1/admin/focus/app-catalog/items': () =>
          Response.json({ code: 'CATALOG_ITEM_EXISTS' }, { status: 409 }),
      },
    })
    await user.click(await screen.findByRole('button', { name: 'Thêm ứng dụng' }))
    const form = screen.getByRole('form', { name: 'Thêm ứng dụng' })
    await user.type(within(form).getByLabelText('Khóa'), 'hulu')
    await user.type(within(form).getByLabelText('Tên hiển thị'), 'Hulu')
    await user.click(within(form).getByRole('radio', { name: 'Video' }))
    await user.type(within(form).getByLabelText('Từ khóa tiêu đề cửa sổ'), 'Hulu')
    await user.click(within(form).getByRole('button', { name: 'Thêm' }))
    expect(await within(form).findByText('Đã có mục dùng khóa này.')).toBeInTheDocument()
    expect(within(form).getByLabelText('Khóa')).toHaveAttribute('aria-invalid', 'true')
  })

  it('sửa ứng dụng họp có sẵn: không đổi được nhóm, gửi kèm version', async () => {
    const { user, calls } = openAdmin()
    await user.click(await screen.findByRole('button', { name: 'Sửa Zoom' }))
    const form = screen.getByRole('form', { name: 'Sửa Zoom' })
    expect(within(form).queryByLabelText('Khóa')).not.toBeInTheDocument()
    expect(within(form).getAllByRole('radio')).toHaveLength(1)
    expect(within(form).getByRole('radio', { name: 'Ứng dụng họp' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Thêm ứng dụng' })).toBeDisabled()
    await user.type(within(form).getByLabelText('Tên tiến trình'), '{enter}ZoomWorkplace.exe')
    await user.click(within(form).getByRole('button', { name: 'Lưu' }))
    expect(await screen.findByText('Đã lưu Zoom.')).toBeInTheDocument()
    expect(calls.find(call => call.method === 'PUT')).toEqual({
      method: 'PUT', path: '/api/v1/admin/focus/app-catalog/items/zoom',
      body: {
        itemKey: 'zoom', displayName: 'Zoom', category: 'MEETING', processNames: ['Zoom.exe', 'ZoomWorkplace.exe'],
        windowTitleKeywords: [], version: 0,
      },
    })
  })

  it('mục vừa bị người khác sửa thì đóng form và tải lại danh mục', async () => {
    const { user, calls, changeItemsOnServer } = openAdmin({
      override: {
        'PUT /api/v1/admin/focus/app-catalog/items/figma': () =>
          Response.json({ code: 'CONCURRENT_UPDATE' }, { status: 409 }),
      },
    })
    await user.click(await screen.findByRole('button', { name: 'Sửa Figma' }))
    changeItemsOnServer(ITEMS.map(item => (item.itemKey === 'figma' ? { ...item, displayName: 'Figma Design', version: 3 } : item)))
    const form = screen.getByRole('form', { name: 'Sửa Figma' })
    await user.type(within(form).getByLabelText('Tên hiển thị'), ' 2')
    await user.click(within(form).getByRole('button', { name: 'Lưu' }))
    expect(await screen.findByText('Mục này vừa được người khác sửa. Đã tải lại danh mục, hãy sửa lại.')).toBeInTheDocument()
    expect(await screen.findByText('Figma Design')).toBeInTheDocument()
    expect(screen.queryByRole('form', { name: 'Sửa Figma' })).not.toBeInTheDocument()
    expect(calls.filter(call => call.method === 'GET' && call.path.endsWith('/items')).length).toBeGreaterThan(1)
  })

  it('lỗi trùng do server báo hiện ở đúng ô', async () => {
    const { user } = openAdmin({
      override: {
        'PUT /api/v1/admin/focus/app-catalog/items/youtube': () => Response.json({
          code: 'VALIDATION_ERROR',
          fieldErrors: [{ field: 'windowTitleKeywords[1]', code: 'DUPLICATE', message: 'already used by netflix' }],
        }, { status: 400 }),
      },
    })
    await user.click(await screen.findByRole('button', { name: 'Sửa YouTube' }))
    const form = screen.getByRole('form', { name: 'Sửa YouTube' })
    await user.type(within(form).getByLabelText('Từ khóa tiêu đề cửa sổ'), '{enter}Netflix')
    await user.click(within(form).getByRole('button', { name: 'Lưu' }))
    expect(await within(form).findByText('Trùng với một mục khác trong danh mục.')).toBeInTheDocument()
    expect(within(form).getByLabelText('Từ khóa tiêu đề cửa sổ')).toHaveAttribute('aria-invalid', 'true')
  })

  it('xóa mục sau khi admin xác nhận', async () => {
    const confirm = vi.spyOn(confirmer, 'ask').mockResolvedValueOnce(false).mockResolvedValueOnce(true)
    const { user, calls } = openAdmin()
    await user.click(await screen.findByRole('button', { name: 'Xóa YouTube' }))
    expect(confirm).toHaveBeenCalledWith(expect.stringContaining('nhóm đang đặt nó làm ngoại lệ sẽ mất ngoại lệ đó'), expect.anything())
    expect(calls.some(call => call.method === 'DELETE')).toBe(false)

    await user.click(screen.getByRole('button', { name: 'Xóa YouTube' }))
    expect(await screen.findByText('Đã xóa YouTube.')).toBeInTheDocument()
    expect(calls.find(call => call.method === 'DELETE')?.path).toBe('/api/v1/admin/focus/app-catalog/items/youtube')
    await waitFor(() => expect(screen.queryByRole('button', { name: 'Xóa YouTube' })).not.toBeInTheDocument())
    expect(within(screen.getByRole('region', { name: 'Video' })).getByText('Chưa có ứng dụng nào.')).toBeInTheDocument()
  })
})
