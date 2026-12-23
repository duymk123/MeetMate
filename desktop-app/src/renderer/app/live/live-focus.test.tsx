import { act, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { Providers } from '@/app/providers'
import { routes } from '@/app/routes'
import type { LiveStatus, MonitoredMeeting, WarningDto } from '@/lib/api/focus'
import { clearAccessToken, setAccessToken } from '@/lib/auth/access-token'
import { session } from '@/lib/auth/session'
import { bindFocusToSession, focusMonitor } from '@/lib/focus/monitor'
import { activeNudges } from '@/lib/focus/nudges'
import type { SubscribeOptions } from '@/lib/realtime/realtime'
import { installFakeAuthBridge, removeFakeAuthBridge } from '@/test/fake-auth-bridge'

// Phần giám sát tập trung của SCR-11 (UC-FOCUS-02, 04) với main giả, hub giả và focus-service giả theo OpenAPI.

type Entry = { topic: string; deliver: (payload: unknown) => void; options: SubscribeOptions }
const hub = vi.hoisted(() => ({ entries: new Set<unknown>() }))
vi.mock('@/lib/realtime/connection', () => ({
  bindRealtimeToSession: () => undefined,
  realtime: {
    status: { get: () => 'connected', subscribe: () => () => undefined },
    subscribe(topic: string, deliver: Entry['deliver'], options: SubscribeOptions = {}) {
      const entry = { topic, deliver, options }
      hub.entries.add(entry)
      return () => hub.entries.delete(entry)
    },
  },
}))

const entries = (name: string) =>
  ([...hub.entries] as Entry[]).filter(({ topic }) => topic === `/topic/meetings/m1/${name}`)
/** Gửi một message rồi chờ màn hình vẽ xong: TanStack Query báo thay đổi ở lượt sau. */
const publish = (name: string, payload: object) =>
  act(async () => {
    entries(name).forEach(({ deliver }) => deliver({ meetingId: 'm1', ...payload }))
    await new Promise((resolve) => setTimeout(resolve, 20))
  })

const USER = { userId: 'u-1', email: 'ha@meetmate.local', displayName: 'Hà', avatarUrl: null, roles: ['USER' as const] }
const PAGE = '/meetings/m1/live'
const ALERT = 'Cảnh báo đã được ghi nhận vào báo cáo cuộc họp'

let fake: ReturnType<typeof installFakeAuthBridge>
let meeting: MonitoredMeeting
let warnings: WarningDto[]
let live: LiveStatus
let meetingFails: boolean
let cameraEnabled: boolean
let calls: string[]

const called = (path: string) => calls.filter((call) => call === path).length

function respond(url: URL, options: RequestInit): Response {
  const path = url.pathname.replace('/api/v1', '')
  const body: unknown = options.body ? JSON.parse(String(options.body)) : null
  calls.push(`${options.method ?? 'GET'} ${path}`)
  if (path === '/notifications/unread-count') return Response.json({ unread: 0 })
  if (path === '/transcripts/m1/segments') return Response.json({ segments: [], hasMore: false })
  if (path === '/teams') return Response.json([])
  if (path === '/meetings/m1') {
    if (meetingFails) return Response.json({ code: 'SERVICE_UNAVAILABLE' }, { status: 503 })
    return Response.json(meeting)
  }
  if (path === '/focus/me/meetings/m1') {
    return Response.json({ meetingId: 'm1', userId: 'u-1', report: null, disputeDeadline: null, warnings })
  }
  if (path === '/focus/meetings/m1/live-status') return Response.json(live)
  const opened = { sessionId: '0d6f2a1c-5b1e-4c2a-9f1e-2b7f6c0d9a11', meetingId: 'm1', userId: 'u-1', openedAt: '' }
  if (path === '/focus/sessions') {
    const now = { nudgeAfterSeconds: 0, warnAfterSeconds: 0 }
    return Response.json({
      session: { ...opened, status: 'ACTIVE' },
      policy: {
        meetingId: 'm1', level: 'MEDIUM', cameraEnabled, appExceptions: [],
        enabledSignals: cameraEnabled
          ? ['S1_OFF_MEETING_APP', 'S2_ABSENT', 'S3_NOT_LOOKING', 'S4_IDLE_SILENT']
          : ['S1_OFF_MEETING_APP', 'S4_IDLE_SILENT'],
        thresholds: { S1_OFF_MEETING_APP: now, S4_IDLE_SILENT: { nudgeAfterSeconds: 300, warnAfterSeconds: 300 } },
      },
      catalogVersion: 1,
    }, { status: 201 })
  }
  if (/^\/focus\/sessions\/[^/]+\/(pause|resume|close)$/.test(path)) return Response.json({ ...opened, status: 'ACTIVE' })
  if (/^\/focus\/sessions\/[^/]+\/warnings$/.test(path)) {
    const warning = {
      warningId: 'w1', meetingId: 'm1', userId: 'u-1', sessionId: opened.sessionId, status: 'RAISED',
      catalogItemName: 'YouTube', ...(body as object),
    } as WarningDto
    warnings = [warning]
    return Response.json(warning, { status: 201 })
  }
  if (path === '/focus/warnings/w1') return Response.json(warnings[0])
  throw new Error('Yêu cầu ngoài hợp đồng: ' + path)
}

function openPage(path = PAGE) {
  const router = createMemoryRouter(routes, { initialEntries: [path] })
  render(<Providers><RouterProvider router={router} /></Providers>)
  return { router, user: userEvent.setup() }
}

beforeEach(() => {
  calls = []
  warnings = []
  meetingFails = false
  cameraEnabled = true
  live = { meetingId: 'm1', distractedCount: 1, monitoredCount: 4, updatedAt: '2026-12-20T03:10:00Z' }
  meeting = {
    meetingId: 'm1', status: 'LIVE', startedAt: new Date(Date.now() - 60_000).toISOString(), myRole: 'PARTICIPANT',
    myStatus: 'JOINED', consentRequired: false, focusPolicy: { enabled: true, level: 'MEDIUM', cameraEnabled: true },
  }
  fake = installFakeAuthBridge()
  setAccessToken({ accessToken: 'access-1', expiresIn: 3_600 })
  vi.stubEnv('VITE_API_BASE_URL', 'http://gateway.test')
  vi.stubGlobal('fetch', async (url: URL, options: RequestInit) => respond(url, options))
  bindFocusToSession()
  session.setAuthenticated(USER)
})

afterEach(() => {
  act(() => session.setAnonymous())
  hub.entries.clear()
  activeNudges.set([])
  clearAccessToken()
  removeFakeAuthBridge()
  localStorage.clear()
  vi.unstubAllGlobals()
  vi.unstubAllEnvs()
})

it('đã vào phòng: hiện đang được giám sát, tín hiệu đang bật, tín hiệu không đọc được; chuyển màn hình vẫn chạy', async () => {
  const { router } = openPage()
  expect(await screen.findByRole('link', { name: 'Đang được giám sát' })).toHaveAttribute('href', PAGE)
  const signals = within(screen.getByRole('list', { name: 'Tín hiệu đang bật' }))
  // Trình duyệt giả của test không có camera.
  await waitFor(() => expect(signals.getAllByRole('listitem').map((item) => item.textContent)).toEqual([
    'Dùng ứng dụng ngoài cuộc họp', 'Không tương tác',
  ]))
  expect(screen.getByText('Máy này không đọc được: rời khỏi máy, không nhìn màn hình.')).toBeInTheDocument()
  // Người tham gia không thấy số người mất tập trung.
  expect(screen.queryByRole('region', { name: 'Số người mất tập trung' })).not.toBeInTheDocument()
  expect(calls).not.toContain('GET /focus/meetings/m1/live-status')

  fake.focus.stop.mockClear()
  await act(() => router.navigate('/teams'))
  expect(screen.getByRole('link', { name: 'Đang được giám sát' })).toBeInTheDocument()
  expect(fake.focus.stop).not.toHaveBeenCalled()
  await act(() => router.navigate(PAGE))
  await screen.findByRole('list', { name: 'Tín hiệu đang bật' })
  expect(called('POST /focus/sessions')).toBe(1)
})

it('cảnh báo được server nhận thì báo người dùng và hiện trong "Cảnh báo của tôi"', async () => {
  openPage()
  const mine = await screen.findByRole('region', { name: 'Cảnh báo của tôi' })
  await within(mine).findByText('Bạn không có cảnh báo nào trong cuộc họp này.')
  await waitFor(() => expect(fake.focus.start).toHaveBeenCalled())
  act(() =>
    fake.emitForeground({ at: Date.now(), kind: 'RESTRICTED', category: 'VIDEO', itemKey: 'youtube', matchedBy: 'TITLE' }),
  )
  expect(await screen.findByText(/^Bạn đang mở ứng dụng ngoài cuộc họp/)).toBeInTheDocument()
  expect(await screen.findByText(ALERT)).toBeInTheDocument()
  expect(await within(mine).findByText('YouTube', { exact: false })).toBeInTheDocument()
})

it('camera hỏng thì nói lý do và cho thử lại; có camera thì theo dõi đủ bốn tín hiệu', async () => {
  const { user } = openPage()
  expect(await screen.findByText('Không tìm thấy camera trên máy này.')).toBeInTheDocument()
  expect(screen.getByText(/Hình camera giám sát chỉ được xử lý trên máy bạn/)).toBeInTheDocument()

  const track = Object.assign(new EventTarget(), { stop: vi.fn() })
  const getUserMedia = vi.fn().mockRejectedValueOnce(new DOMException('x', 'NotAllowedError'))
    .mockResolvedValue({ getTracks: () => [track], getVideoTracks: () => [track] })
  const worker: { onmessage?: (event: { data: object }) => void; postMessage(): void; terminate(): void } = {
    postMessage: () => undefined,
    terminate: () => undefined,
  }
  vi.stubGlobal('Worker', function () {
    return worker
  })
  vi.stubGlobal('MediaStreamTrackProcessor', class { readable = {} })
  Object.defineProperty(navigator, 'mediaDevices', { configurable: true, value: { getUserMedia } })
  try {
    await user.click(screen.getByRole('button', { name: 'Thử lại camera' }))
    expect(await screen.findByText(/^Windows đang chặn camera/)).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Thử lại camera' }))
    worker.onmessage?.({ data: { type: 'sample', at: Date.now(), facePresent: true, yaw: 0, pitch: 0 } })
    await waitFor(() => expect(screen.queryByRole('button', { name: 'Thử lại camera' })).not.toBeInTheDocument())
    expect(within(screen.getByRole('list', { name: 'Tín hiệu đang bật' })).getAllByRole('listitem')).toHaveLength(4)
    // Ô camera của tôi: có hình, đổi nhãn ngay khi không thấy mặt, ẩn hình thì vẫn theo dõi.
    const mine = within(await screen.findByRole('region', { name: 'Camera của bạn' }))
    expect(await mine.findByLabelText('Hình camera của bạn')).toBeInTheDocument()
    worker.onmessage?.({ data: { type: 'sample', at: Date.now(), facePresent: false, yaw: 0, pitch: 0 } })
    expect(await mine.findByText('Không thấy bạn', {}, { timeout: 3_000 })).toBeInTheDocument()
    await user.click(mine.getByRole('button', { name: 'Ẩn hình' }))
    expect(mine.queryByLabelText('Hình camera của bạn')).not.toBeInTheDocument()
    expect(mine.getByText('Không thấy bạn')).toBeInTheDocument()
    expect(track.stop).not.toHaveBeenCalled()
    await user.click(screen.getByRole('button', { name: 'Tạm dừng giám sát' }))
    expect(track.stop).toHaveBeenCalled()
  } finally {
    Reflect.deleteProperty(navigator, 'mediaDevices')
  }
})

it('cuộc họp tắt camera thì không nhắc gì tới camera', async () => {
  cameraEnabled = false
  openPage()
  const signals = within(await screen.findByRole('list', { name: 'Tín hiệu đang bật' }))
  expect(signals.getAllByRole('listitem')).toHaveLength(2)
  await waitFor(() => expect(fake.focus.start).toHaveBeenCalled())
  expect(screen.queryByText(/camera/i)).not.toBeInTheDocument()
})

it('tạm dừng rồi tiếp tục giám sát', async () => {
  const { user } = openPage()
  await user.click(await screen.findByRole('button', { name: 'Tạm dừng giám sát' }))
  expect(await screen.findByRole('link', { name: 'Bạn đã tạm dừng giám sát' })).toBeInTheDocument()
  expect(screen.queryByRole('list', { name: 'Tín hiệu đang bật' })).not.toBeInTheDocument()
  expect(fake.focus.stop).toHaveBeenCalled()
  await user.click(await screen.findByRole('button', { name: 'Tiếp tục giám sát' }))
  expect(await screen.findByRole('link', { name: 'Đang được giám sát' })).toBeInTheDocument()
  await waitFor(() => expect(calls.filter((call) => /pause|resume/.test(call)).map((call) => call.split('/').pop()))
    .toEqual(['pause', 'resume']))
})

it('chủ trì thấy số người mất tập trung, cập nhật theo topic, bỏ message cũ, nối lại thì tải lại', async () => {
  meeting.myRole = 'HOST'
  openPage()
  const count = await screen.findByRole('region', { name: 'Số người mất tập trung' })
  expect(await within(count).findByText('1 trên 4 người đang mất tập trung')).toBeInTheDocument()
  await publish('focus', { distractedCount: 2, monitoredCount: 4, updatedAt: '2026-12-20T03:11:00Z' })
  expect(within(count).getByText('2 trên 4 người đang mất tập trung')).toBeInTheDocument()
  await publish('focus', { distractedCount: 0, monitoredCount: 4, updatedAt: '2026-12-20T03:09:00Z' })
  await publish('focus', { distractedCount: 'x' })
  await publish('focus', { meetingId: 'm2', distractedCount: 9, monitoredCount: 9, updatedAt: '2026-12-20T03:12:00Z' })
  expect(within(count).getByText('2 trên 4 người đang mất tập trung')).toBeInTheDocument()
  live = { ...live, distractedCount: 0, monitoredCount: 0, updatedAt: '2026-12-20T03:13:00Z' }
  await act(async () => entries('focus').forEach(({ options }) => options.onResync?.()))
  expect(await within(count).findByText('Chưa có ai đang được giám sát')).toBeInTheDocument()
})

it('chưa vào phòng thì không giám sát; vào phòng rồi thì tự bắt đầu', async () => {
  meeting.myStatus = 'INVITED'
  openPage()
  expect(await screen.findByText('Bạn chưa vào phòng họp này nên chưa được giám sát.')).toBeInTheDocument()
  expect(calls).not.toContain('POST /focus/sessions')
  // Người khác vào phòng: danh sách người trong phòng tải lại, giám sát của tôi không đổi.
  await publish('state', { kind: 'PARTICIPANT_JOINED', userId: 'u-2' })
  expect(calls).not.toContain('POST /focus/sessions')
  meeting.myStatus = 'JOINED'
  await publish('state', { kind: 'PARTICIPANT_JOINED', userId: 'u-1' })
  expect(await screen.findByRole('link', { name: 'Đang được giám sát' })).toBeInTheDocument()
})

it('cuộc họp kết thúc thì ngừng giám sát, chỉ báo ở đầu trang mất', async () => {
  openPage()
  await screen.findByRole('link', { name: 'Đang được giám sát' })
  meeting.status = 'ENDED'
  await publish('state', { kind: 'STATUS_CHANGED', status: 'ENDED' })
  expect(await screen.findByRole('heading', { name: 'Cuộc họp đã kết thúc' })).toBeInTheDocument()
  expect(screen.getByText(/^Ghi âm và giám sát đã dừng/)).toBeInTheDocument()
  expect(screen.queryByRole('link', { name: 'Đang được giám sát' })).not.toBeInTheDocument()
  expect(focusMonitor.state.get().status).toBe('off')
})

it('cuộc họp không bật giám sát thì nói rõ và không mở phiên', async () => {
  meeting.focusPolicy.enabled = false
  openPage()
  expect(await screen.findByText('Cuộc họp này không bật giám sát tập trung.')).toBeInTheDocument()
  expect(calls.filter((call) => call.includes('/focus/'))).toEqual([])
})

it('không tải được cuộc họp thì báo lỗi và thử lại được', async () => {
  meetingFails = true
  const { user } = openPage()
  const panel = await screen.findByRole('region', { name: 'Giám sát tập trung' })
  const alert = await within(panel).findByRole('alert')
  meetingFails = false
  await user.click(within(alert).getByRole('button', { name: 'Thử lại' }))
  expect(await screen.findByRole('link', { name: 'Đang được giám sát' })).toBeInTheDocument()
})
