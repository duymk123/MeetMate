import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { afterEach, expect, it, vi } from 'vitest'
import { Providers } from '@/app/providers'
import { routes } from '@/app/routes'
import { MyWarningsPanel } from '@/components/features/focus/my-warnings-panel'
import type { MyFocusMeeting, ParticipantFocusDetail, WarningDto } from '@/lib/api/focus'
import { DEV_USERS } from '@/lib/auth/dev-users'
import { session } from '@/lib/auth/session'

afterEach(() => {
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
  vi.unstubAllEnvs()
  session.setAnonymous()
})

const DAY = 24 * 60 * 60_000
const fromNow = (ms: number) => new Date(Date.now() + ms).toISOString()
const REASON = 'Em mở tài liệu thiết kế trên trình duyệt để trình bày'

function warning(values: Partial<WarningDto> = {}): WarningDto {
  return {
    warningId: 'w1', sessionId: 's1', meetingId: 'm1', userId: 'me', signal: 'S1_OFF_MEETING_APP', appCategory: 'VIDEO',
    catalogItemKey: 'youtube', catalogItemName: 'YouTube', startedAt: '2026-12-15T03:00:00Z',
    endedAt: '2026-12-15T03:04:20Z', durationSeconds: 260, offsetMs: 0, confidence: 1, status: 'RAISED', dispute: null,
    ...values,
  }
}

function focusDetail(values: Partial<ParticipantFocusDetail> = {}): ParticipantFocusDetail {
  return {
    meetingId: 'm1', meetingTitle: 'Họp sprint 3', userId: 'me', disputeDeadline: fromNow(6 * DAY),
    report: {
      userId: 'me', displayName: 'Hà', monitoredSeconds: 3000, selfPausedSeconds: 120, focusRatio: 0.747,
      warningCounts: { S1_OFF_MEETING_APP: 1 }, distractedSeconds: { S1_OFF_MEETING_APP: 260 },
      unavailableSignals: [], pendingDisputes: 0,
    },
    warnings: [warning()],
    ...values,
  }
}

const problem = (status: number, code: string) => Response.json({ code, message: code, timestamp: '', path: '' }, { status })

interface Server {
  detail?: ParticipantFocusDetail | (() => Response)
  list?: (page: number) => Response
  /** Trả response riêng cho thao tác ghi; bỏ trống thì chuyển trạng thái như focus-service. */
  write?: (action: string) => Response
}

// focus-service giả theo docs/api/focus-service-openapi.yaml.
function stubServer({ detail = focusDetail(), list, write }: Server) {
  const calls: string[] = []
  const reasons: string[] = []
  let current = detail
  vi.stubEnv('VITE_API_BASE_URL', 'http://gateway.test')
  vi.stubGlobal('fetch', async (url: URL, options: RequestInit) => {
    calls.push(`${options.method ?? 'GET'} ${url.pathname}${url.search}`)
    const action = /^\/api\/v1\/focus\/warnings\/([^/]+)\/(acknowledge|disputes)$/.exec(url.pathname)
    if (action && options.method === 'POST' && typeof current === 'object') {
      if (write) return write(action[2] ?? '')
      const body = options.body ? (JSON.parse(String(options.body)) as { reason: string }) : null
      if (body) reasons.push(body.reason)
      const next: Partial<WarningDto> = body
        ? { status: 'DISPUTED', dispute: { reason: body.reason, submittedAt: fromNow(0), decision: null } }
        : { status: 'ACKNOWLEDGED' }
      const warnings = current.warnings.map((item) => (item.warningId === action[1] ? { ...item, ...next } : item))
      current = { ...current, warnings }
      return Response.json(warnings.find((item) => item.warningId === action[1]), { status: body ? 201 : 200 })
    }
    if (url.pathname === '/api/v1/focus/me/meetings') return (list ?? (() => listOf([])))(Number(url.searchParams.get('page')))
    if (url.pathname === '/api/v1/focus/me/meetings/m1') {
      return typeof current === 'function' ? current() : Response.json(current)
    }
    throw new Error('Yêu cầu ngoài hợp đồng: ' + url.pathname)
  })
  session.setAuthenticated(DEV_USERS.user)
  return {
    calls, reasons,
    setDetail: (next: ParticipantFocusDetail) => { current = next },
  }
}

function listOf(content: MyFocusMeeting[], number = 0, totalPages = 1) {
  return Response.json({ content, page: { size: 20, number, totalElements: content.length, totalPages } })
}

function open(path: string, server: Server = {}) {
  const stub = stubServer(server)
  const router = createMemoryRouter(routes, { initialEntries: [path] })
  render(<Providers><RouterProvider router={router} /></Providers>)
  return { ...stub, router, user: userEvent.setup() }
}

it('vào SCR-17 từ menu, thấy các cuộc họp và mở được chi tiết', async () => {
  const meetings: MyFocusMeeting[] = [
    { meetingId: 'live', meetingTitle: 'Họp đang diễn ra', endedAt: null, warningCount: 0, disputeDeadline: null },
    { meetingId: 'm1', meetingTitle: 'Họp sprint 3', endedAt: '2026-12-15T04:00:00Z', warningCount: 2, disputeDeadline: fromNow(DAY) },
  ]
  const { user, router } = open('/settings/profile', { list: () => listOf(meetings) })
  await user.click(await screen.findByRole('link', { name: 'Tập trung của tôi' }))
  expect(router.state.location.pathname).toBe('/focus/me')
  expect(await screen.findByRole('link', { name: /Họp đang diễn ra/ })).toHaveTextContent('Đang diễn ra0 cảnh báo')
  const ended = screen.getByRole('link', { name: /Họp sprint 3/ })
  expect(ended).toHaveTextContent(/Kết thúc 15\/12\/2026 .*2 cảnh báoHạn giải trình/)
  expect(screen.queryByRole('navigation', { name: 'Phân trang' })).not.toBeInTheDocument()

  await user.click(ended)
  expect(await screen.findByRole('heading', { name: 'Họp sprint 3' })).toBeInTheDocument()
  expect(router.state.location.pathname).toBe('/focus/me/m1')
})

it('danh sách rỗng, lỗi có nút thử lại, và chuyển trang', async () => {
  let broken = true
  const item = (id: string): MyFocusMeeting => ({ meetingId: id, meetingTitle: 'Cuộc họp ' + id, endedAt: null, warningCount: 0 })
  const { user, calls } = open('/focus/me', {
    list: (page) => (broken ? problem(403, 'FORBIDDEN') : listOf([item(String(page + 1))], page, 2)),
  })
  expect(await screen.findByRole('alert')).toBeInTheDocument()
  broken = false
  await user.click(screen.getByRole('button', { name: 'Thử lại' }))
  expect(await screen.findByText('Cuộc họp 1')).toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Trang trước' })).toBeDisabled()
  await user.click(screen.getByRole('button', { name: 'Trang sau' }))
  expect(await screen.findByText('Cuộc họp 2')).toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Trang sau' })).toBeDisabled()
  expect(calls.at(-1)).toBe('GET /api/v1/focus/me/meetings?page=1&size=20')
})

it('chưa có cuộc họp nào thì báo rỗng', async () => {
  open('/focus/me')
  expect(await screen.findByText('Chưa có cuộc họp nào còn dữ liệu giám sát của bạn.')).toBeInTheDocument()
})

it('chi tiết hiện báo cáo và cảnh báo, không nhắc tới tên cửa sổ', async () => {
  open('/focus/me/m1', {
    detail: focusDetail({
      report: { ...focusDetail().report!, unavailableSignals: ['S2_ABSENT', 'S3_NOT_LOOKING'] },
      warnings: [
        warning(),
        warning({ warningId: 'w2', signal: 'S4_IDLE_SILENT', appCategory: null, catalogItemName: null, endedAt: null, durationSeconds: null }),
        warning({
          warningId: 'w3', catalogItemName: null, appCategory: 'SOCIAL', status: 'DISMISSED',
          dispute: { reason: REASON, submittedAt: fromNow(-DAY), decision: 'DISMISS', response: 'Đồng ý' },
        }),
      ],
    }),
  })
  const report = await screen.findByRole('region', { name: 'Báo cáo' })
  expect(within(report).getByText('74,7%')).toBeInTheDocument()
  expect(within(report).getByText('50 phút')).toBeInTheDocument()
  expect(within(report).getByText('Không có dữ liệu camera.')).toBeInTheDocument()
  expect(within(report).getByRole('row', { name: 'Dùng ứng dụng ngoài cuộc họp 1 4 phút 20 giây' })).toBeInTheDocument()

  const [youtube, idle, dismissed] = screen.getAllByRole('article')
  expect(youtube).toHaveTextContent('Dùng ứng dụng ngoài cuộc họp · YouTube')
  expect(youtube).toHaveTextContent('kéo dài 4 phút 20 giây')
  expect(idle).toHaveTextContent('chưa kết thúc')
  expect(dismissed).toHaveTextContent('· Mạng xã hội, nhắn tin')
  expect(dismissed).toHaveTextContent('Chủ trì đã bỏ cảnh báo')
  expect(dismissed).toHaveTextContent('Phản hồi của chủ trìĐồng ý')
  expect(within(dismissed!).queryByRole('button')).not.toBeInTheDocument()
})

it('xác nhận một cảnh báo rồi vẫn giải trình được', async () => {
  const { user, calls } = open('/focus/me/m1')
  await user.click(await screen.findByRole('button', { name: 'Tôi xác nhận' }))
  expect(await screen.findByText('Đã xác nhận')).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Tôi xác nhận' })).not.toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Giải trình' })).toBeInTheDocument()
  expect(calls).toContain('POST /api/v1/focus/warnings/w1/acknowledge')
})

it('gửi giải trình 10 đến 1000 ký tự, đã bỏ khoảng trắng hai đầu', async () => {
  const { user, reasons } = open('/focus/me/m1')
  await user.click(await screen.findByRole('button', { name: 'Giải trình' }))
  const box = screen.getByRole('textbox', { name: 'Lý do giải trình' })
  await user.type(box, '   quá ngắn   ')
  await user.click(screen.getByRole('button', { name: 'Gửi giải trình' }))
  expect(await screen.findByText('Lý do cần từ 10 đến 1000 ký tự.')).toBeInTheDocument()
  expect(reasons).toEqual([])

  await user.clear(box)
  await user.type(box, `  ${REASON} `)
  await user.click(screen.getByRole('button', { name: 'Gửi giải trình' }))
  expect(await screen.findByText('Chờ chủ trì xử lý')).toBeInTheDocument()
  expect(reasons).toEqual([REASON])
  expect(screen.getByText(REASON)).toBeInTheDocument()
  expect(screen.queryByRole('textbox')).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Giải trình' })).not.toBeInTheDocument()
})

it('hủy giải trình thì không gửi gì', async () => {
  const { user, calls } = open('/focus/me/m1')
  await user.click(await screen.findByRole('button', { name: 'Giải trình' }))
  await user.click(screen.getByRole('button', { name: 'Hủy' }))
  expect(screen.getByRole('button', { name: 'Giải trình' })).toBeInTheDocument()
  expect(calls.filter((call) => call.startsWith('POST'))).toEqual([])
})

it('quá hạn thì không có nút giải trình', async () => {
  open('/focus/me/m1', { detail: focusDetail({ disputeDeadline: fromNow(-1000) }) })
  expect(await screen.findByRole('button', { name: 'Tôi xác nhận' })).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Giải trình' })).not.toBeInTheDocument()
})

it('server từ chối giải trình thì hiện lý do và tải lại trạng thái', async () => {
  const { user, setDetail } = open('/focus/me/m1', { write: () => problem(409, 'DISPUTE_ALREADY_EXISTS') })
  await user.click(await screen.findByRole('button', { name: 'Giải trình' }))
  await user.type(screen.getByRole('textbox'), REASON)
  // Đã giải trình từ máy khác.
  setDetail(focusDetail({ warnings: [warning({ status: 'DISPUTED', dispute: { reason: 'Gửi từ máy khác', submittedAt: fromNow(0) } })] }))
  await user.click(screen.getByRole('button', { name: 'Gửi giải trình' }))
  expect(await screen.findByText('Bạn đã giải trình cảnh báo này rồi.')).toBeInTheDocument()
  expect(await screen.findByText('Gửi từ máy khác')).toBeInTheDocument()
})

it('dữ liệu đã xóa thì báo hết hạn, không có nút thử lại', async () => {
  open('/focus/me/m1', { detail: () => problem(410, 'FOCUS_REPORT_EXPIRED') })
  expect(await screen.findByText('Dữ liệu giám sát của cuộc họp này đã hết hạn và đã bị xóa.')).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Thử lại' })).not.toBeInTheDocument()
})

it('không có cảnh báo, hoặc không có khoảng nào được giám sát', async () => {
  open('/focus/me/m1', { detail: focusDetail({ report: null, warnings: [] }) })
  expect(await screen.findByText('Bạn không có cảnh báo nào trong cuộc họp này.')).toBeInTheDocument()
  expect(screen.getByText('Bạn không có khoảng thời gian nào được giám sát trong cuộc họp này.')).toBeInTheDocument()
})

it('SCR-11 "Cảnh báo của tôi": trong lúc họp xem và xác nhận được, chưa giải trình được', async () => {
  const { calls } = stubServer({ detail: focusDetail({ report: null, disputeDeadline: null }) })
  render(<Providers><MyWarningsPanel meetingId="m1" /></Providers>)
  expect(await screen.findByRole('article')).toHaveTextContent('YouTube')
  expect(screen.queryByRole('button', { name: 'Giải trình' })).not.toBeInTheDocument()
  await userEvent.click(screen.getByRole('button', { name: 'Tôi xác nhận' }))
  await waitFor(() => expect(calls.filter((call) => call === 'GET /api/v1/focus/me/meetings/m1')).toHaveLength(2))
  expect(await screen.findByText('Đã xác nhận')).toBeInTheDocument()
})
