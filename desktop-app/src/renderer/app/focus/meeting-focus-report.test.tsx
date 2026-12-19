import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { afterEach, expect, it, vi } from 'vitest'
import { Providers } from '@/app/providers'
import { routes } from '@/app/routes'
import type { MeetingFocusReport, ParticipantFocusDetail, ParticipantReportDto, WarningDto } from '@/lib/api/focus'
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
const PAGE = '/meetings/m1/focus-report'

function warning(values: Partial<WarningDto> = {}): WarningDto {
  return {
    warningId: 'w1', sessionId: 's1', meetingId: 'm1', userId: 'ha', signal: 'S1_OFF_MEETING_APP', appCategory: 'VIDEO',
    catalogItemKey: 'youtube', catalogItemName: 'YouTube', startedAt: '2026-12-15T03:05:00Z',
    endedAt: '2026-12-15T03:09:20Z', durationSeconds: 260, offsetMs: 300_000, confidence: 1, status: 'RAISED', dispute: null,
    ...values,
  }
}

function person(values: Partial<ParticipantReportDto> = {}): ParticipantReportDto {
  return {
    userId: 'ha', displayName: 'Hà', monitoredSeconds: 2880, selfPausedSeconds: 120, focusRatio: 0.747,
    warningCounts: { S1_OFF_MEETING_APP: 1, S4_IDLE_SILENT: 2 }, distractedSeconds: { S1_OFF_MEETING_APP: 260 },
    unavailableSignals: [], pendingDisputes: 0, ...values,
  }
}

function meetingReport(values: Partial<MeetingFocusReport> = {}): MeetingFocusReport {
  return {
    meetingId: 'm1', generatedAt: '2026-12-15T04:00:00Z', disputeDeadline: fromNow(6 * DAY), reviewDeadline: fromNow(9 * DAY),
    participants: [
      person({ pendingDisputes: 1 }),
      person({ userId: 'an', displayName: 'An', focusRatio: 1, warningCounts: {}, unavailableSignals: ['S2_ABSENT', 'S3_NOT_LOOKING'] }),
    ],
    timeline: [warning()],
    ...values,
  }
}

const DISPUTED = warning({
  status: 'DISPUTED', dispute: { reason: 'Em mở video hướng dẫn cho cả nhóm xem', submittedAt: fromNow(-DAY), decision: null },
})

const problem = (status: number, code: string, extra: object = {}) =>
  Response.json({ code, message: code, timestamp: '', path: '', ...extra }, { status })

interface Server {
  report?: MeetingFocusReport | (() => Response)
  warnings?: WarningDto[]
  detail?: () => Response
}

// focus-service giả theo docs/api/focus-service-openapi.yaml.
function open(path: string, { report = meetingReport(), warnings = [DISPUTED], detail }: Server = {}) {
  const calls: string[] = []
  const bodies: unknown[] = []
  let current = warnings
  vi.stubEnv('VITE_API_BASE_URL', 'http://gateway.test')
  vi.stubGlobal('fetch', async (url: URL, options: RequestInit) => {
    calls.push(`${options.method ?? 'GET'} ${url.pathname.replace('/api/v1/focus', '')}`)
    if (url.pathname === '/api/v1/focus/meetings/m1/report') return typeof report === 'function' ? report() : Response.json(report)
    if (url.pathname === '/api/v1/focus/meetings/m1/report/participants/ha') {
      return detail?.() ?? Response.json({
        meetingId: 'm1', meetingTitle: 'Họp sprint 3', userId: 'ha', disputeDeadline: fromNow(6 * DAY),
        report: person(), warnings: current,
      } satisfies ParticipantFocusDetail)
    }
    if (url.pathname === '/api/v1/focus/warnings/w1/dispute-resolution' && options.method === 'POST') {
      const body = JSON.parse(String(options.body)) as { decision: string; response?: string }
      bodies.push(body)
      current = current.map((item) => ({ ...item, status: body.decision === 'DISMISS' ? 'DISMISSED' : 'UPHELD' }))
      return Response.json(current[0])
    }
    throw new Error('Yêu cầu ngoài hợp đồng: ' + url.pathname)
  })
  session.setAuthenticated(DEV_USERS.user)
  const router = createMemoryRouter(routes, { initialEntries: [path] })
  render(<Providers><RouterProvider router={router} /></Providers>)
  return { calls, bodies, router, user: userEvent.setup() }
}

it('bảng từng người có số liệu, giải trình chờ xử lý và ghi chú thiếu camera', async () => {
  open(PAGE)
  expect(await screen.findByText('1 giải trình đang chờ bạn xử lý.')).toBeInTheDocument()
  const table = screen.getByRole('table')
  expect(within(table).getByRole('row', { name: 'Hà 74,7% 48 phút 2 phút 3 1' })).toBeInTheDocument()
  expect(within(table).getByRole('row', { name: /^An ?Không có dữ liệu camera 100% 48 phút 2 phút 0 0$/ })).toBeInTheDocument()
  expect(screen.getByText(/^Hạn giải trình .* Hạn xử lý giải trình /)).toBeInTheDocument()
})

it('dòng thời gian đặt cảnh báo theo phút của cuộc họp, tách dòng theo người và tín hiệu', async () => {
  const { user, router } = open(PAGE, {
    report: meetingReport({
      timeline: [
        warning(),
        warning({ warningId: 'w2', signal: 'S4_IDLE_SILENT', appCategory: null, catalogItemName: null, offsetMs: 1_500_000, durationSeconds: 600 }),
        warning({ warningId: 'w3', status: 'DISMISSED', offsetMs: 2_700_000, durationSeconds: 60 }),
      ],
    }),
  })
  const timeline = await screen.findByRole('region', { name: 'Dòng thời gian cảnh báo' })
  // Cuộc họp dài ít nhất 2880 + 120 giây, tức 50 phút. An không có cảnh báo nên không có dòng.
  const ha = within(timeline).getByRole('group', { name: 'Hà' })
  expect(within(timeline).queryByRole('group', { name: 'An' })).not.toBeInTheDocument()
  expect(within(ha).getByText('Dùng ứng dụng ngoài cuộc họp')).toBeInTheDocument()
  expect(within(ha).getByText('Không tương tác')).toBeInTheDocument()
  const youtube = within(ha).getByRole('button', { name: /^Dùng ứng dụng ngoài cuộc họp · YouTube · .*kéo dài 4 phút 20 giây · Chưa xác nhận$/ })
  expect(youtube).toHaveStyle({ left: '10%' })
  expect(parseFloat(youtube.style.width)).toBeCloseTo(8.667, 2)
  expect(within(ha).getByRole('button', { name: /^Không tương tác · / })).toHaveStyle({ left: '50%', width: '20%' })
  expect(within(timeline).getByText('Vạch nhạt là cảnh báo chủ trì đã bỏ, không tính vào số liệu.')).toBeInTheDocument()

  // Chi tiết hiện cả khi đi bằng bàn phím.
  youtube.focus()
  expect(await within(timeline).findByText(/^Dùng ứng dụng ngoài cuộc họp · YouTube · /)).toBeInTheDocument()
  await user.click(youtube)
  expect(router.state.location.pathname).toBe(PAGE + '/ha')
})

it('mở một người từ bảng rồi bỏ cảnh báo, hai báo cáo được tải lại', async () => {
  const { user, calls, bodies, router } = open(PAGE)
  await user.click(await screen.findByRole('link', { name: 'Hà' }))
  expect(await screen.findByRole('heading', { name: 'Hà' })).toBeInTheDocument()
  expect(router.state.location.pathname).toBe(PAGE + '/ha')
  expect(screen.getByText(/^Họp sprint 3 · Hạn xử lý giải trình /)).toBeInTheDocument()
  expect(screen.getByText('Em mở video hướng dẫn cho cả nhóm xem')).toBeInTheDocument()

  const count = (path: string) => calls.filter((call) => call === 'GET ' + path).length
  const before = count('/meetings/m1/report')
  await user.click(screen.getByRole('radio', { name: 'Bỏ cảnh báo' }))
  await user.click(screen.getByRole('button', { name: 'Gửi quyết định' }))
  expect(await screen.findByText('Chủ trì đã bỏ cảnh báo')).toBeInTheDocument()
  expect(bodies).toEqual([{ decision: 'DISMISS' }])
  expect(screen.queryByRole('button', { name: 'Gửi quyết định' })).not.toBeInTheDocument()
  await waitFor(() => expect(count('/meetings/m1/report')).toBe(before + 1))
  expect(count('/meetings/m1/report/participants/ha')).toBe(2)
})

it('quá hạn xử lý thì vẫn đọc được giải trình nhưng không có form', async () => {
  open(PAGE + '/ha', { report: meetingReport({ reviewDeadline: fromNow(-1000) }) })
  expect(await screen.findByText('Họp sprint 3 · Đã hết hạn xử lý giải trình')).toBeInTheDocument()
  expect(screen.getByText('Em mở video hướng dẫn cho cả nhóm xem')).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Gửi quyết định' })).not.toBeInTheDocument()
})

it('không có ai được giám sát, hoặc không có cảnh báo nào', async () => {
  open(PAGE, { report: meetingReport({ participants: [], timeline: [] }) })
  expect(await screen.findByText('Không có ai được giám sát trong cuộc họp này.')).toBeInTheDocument()
  expect(screen.queryByRole('table')).not.toBeInTheDocument()
})

it('không có cảnh báo thì vẫn có bảng', async () => {
  open(PAGE, { report: meetingReport({ timeline: [] }) })
  expect(await screen.findByText('Không có cảnh báo nào trong cuộc họp này.')).toBeInTheDocument()
  expect(screen.getByRole('table')).toBeInTheDocument()
})

it('báo cáo chưa tạo xong thì thử lại được', async () => {
  let ready = false
  const { user } = open(PAGE, { report: () => (ready ? Response.json(meetingReport()) : problem(409, 'REPORT_NOT_READY')) })
  expect(await screen.findByRole('alert')).toHaveTextContent('Chưa có báo cáo. Báo cáo được tạo ngay sau khi cuộc họp kết thúc.')
  ready = true
  await user.click(screen.getByRole('button', { name: 'Thử lại' }))
  expect(await screen.findByRole('table')).toBeInTheDocument()
})

it.each([
  [403, 'FORBIDDEN', 'Chỉ chủ trì cuộc họp mới xem được báo cáo này.'],
  [404, 'NOT_FOUND', 'Không tìm thấy báo cáo tập trung này.'],
])('lỗi %i không có nút thử lại', async (status, code, message) => {
  open(PAGE, { report: () => problem(status, code) })
  expect(await screen.findByRole('alert')).toHaveTextContent(message)
  expect(screen.queryByRole('button', { name: 'Thử lại' })).not.toBeInTheDocument()
})

it('dữ liệu từng người đã xóa thì còn số liệu chung không có tên', async () => {
  const anonymousSummary = { monitoredParticipants: 4, averageFocusRatio: 0.812, warningCounts: { S2_ABSENT: 3 } }
  open(PAGE, { report: () => problem(410, 'FOCUS_REPORT_EXPIRED', { anonymousSummary }) })
  expect(await screen.findByRole('alert')).toHaveTextContent('dữ liệu từng người đã bị xóa')
  const summary = screen.getByRole('region', { name: 'Số liệu chung' })
  expect(summary).toHaveTextContent('Số người được giám sát4')
  expect(summary).toHaveTextContent('Thời gian tập trung trung bình81,2%')
  expect(summary).toHaveTextContent('Rời khỏi máy3 cảnh báo')
  expect(screen.queryByRole('button', { name: 'Thử lại' })).not.toBeInTheDocument()
})

it('chi tiết một người đã bị xóa thì báo hết hạn', async () => {
  const expired = () => problem(410, 'FOCUS_REPORT_EXPIRED')
  open(PAGE + '/ha', { report: expired, detail: expired })
  expect(await screen.findByRole('alert')).toHaveTextContent('dữ liệu từng người đã bị xóa')
  expect(screen.queryByRole('button', { name: 'Thử lại' })).not.toBeInTheDocument()
  expect(screen.getByRole('link', { name: 'Báo cáo cả cuộc họp' })).toHaveAttribute('href', expect.stringContaining(PAGE))
})
