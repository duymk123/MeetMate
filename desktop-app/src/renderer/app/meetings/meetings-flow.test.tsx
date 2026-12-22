import { act, screen, waitFor, within } from '@testing-library/react'
import { beforeEach, expect, it, vi } from 'vitest'
import type { MeetingDetail } from '@/lib/api/meetings'
import { currentRoom } from '@/lib/meeting/room'
import { installFakeAuthBridge, removeFakeAuthBridge } from '@/test/fake-auth-bridge'
import { failWith, openApp, pageOf, type Call } from '@/test/open-app'
import { TEST_USERS } from '@/test/users'

// SCR-08, SCR-09, SCR-10 và phần điều khiển của SCR-11 (UC-MEET-01 đến UC-MEET-09) với backend giả theo OpenAPI.

const hub = vi.hoisted(() => ({ entries: new Set<{ topic: string; deliver(payload: unknown): void }>() }))
vi.mock('@/lib/realtime/connection', () => ({
  bindRealtimeToSession: () => undefined,
  realtime: {
    status: { get: () => 'connected', subscribe: () => () => undefined },
    subscribe(topic: string, deliver: (payload: unknown) => void) {
      const entry = { topic, deliver }
      hub.entries.add(entry)
      return () => hub.entries.delete(entry)
    },
  },
}))

const me = TEST_USERS.user
const other = { userId: '00000000-0000-4000-8000-000000000009', displayName: 'Minh' }
const team = { teamId: 't1', name: 'Nhóm MeetMate', myRole: 'OWNER', memberCount: 2 }
let meeting: MeetingDetail
let agreed: boolean

function backend({ method, path, body }: Call): unknown {
  if (path === '/teams') return [team]
  if (path === '/team-invitations/me') return []
  if (path === '/teams/t1/members') return [
    { ...me, role: 'OWNER', joinedAt: '2026-12-01T00:00:00Z' }, { ...other, role: 'MEMBER', joinedAt: '2026-12-01T00:00:00Z' }]
  if (path === '/teams/t1/focus-policy') return { focusEnabledByDefault: true, cameraAllowed: false, defaultLevel: 'STRICT', appExceptions: [], version: 1 }
  if (path === '/meetings' && method === 'POST') return Response.json({ ...meeting, ...(body as object), focusPolicy: meeting.focusPolicy, agenda: [] }, { status: 201 })
  if (path === '/meetings/me') return pageOf([meeting])
  if (path === '/meetings/m1') {
    if (method === 'PATCH') meeting = { ...meeting, title: String(body?.title), version: meeting.version + 1 }
    return meeting
  }
  if (path === '/meetings/m1/terms') return { meetingId: 'm1', termsVersion: 2, sections: [
    { key: 'recording', title: 'Ghi âm và phiên âm', body: 'Cuộc họp được ghi âm.' }], myConsent: agreed ? { termsVersion: 2, consentedAt: '2026-12-22T01:00:00Z' } : null }
  if (path === '/meetings/m1/consent') { agreed = true; return { termsVersion: 2, consentedAt: '2026-12-22T01:00:00Z' } }
  if (path === '/meetings/m1/join') { meeting = { ...meeting, myStatus: 'JOINED' }; return { meeting, sendsAudio: true, heartbeatIntervalSeconds: 30 } }
  if (path === '/meetings/m1/leave') { meeting = { ...meeting, myStatus: 'LEFT' }; return null }
  const change = { start: 'LIVE', pause: 'PAUSED', resume: 'LIVE', end: 'ENDED' }[path.replace('/meetings/m1/', '')]
  if (change) return (meeting = { ...meeting, status: change as MeetingDetail['status'], startedAt: new Date().toISOString() })
  if (path === '/meetings/m1/cancel') return (meeting = { ...meeting, status: 'CANCELLED' })
  if (path === '/meetings/m1/bookmarks') return method === 'POST'
    ? { bookmarkId: 'b1', createdBy: me, offsetMs: 61_000, note: body?.note, createdAt: '2026-12-22T01:00:00Z' } : []
  if (path === '/transcripts/m1/segments') return { segments: [], hasMore: false }
  if (path === '/meetings/m1/heartbeat') return null
  return undefined
}

beforeEach(() => {
  agreed = false
  hub.entries.clear()
  meeting = {
    meetingId: 'm1', teamId: 't1', teamName: 'Nhóm MeetMate', title: 'Họp tuần', status: 'SCHEDULED', captureMode: 'PER_DEVICE',
    scheduledStartAt: new Date(Date.now() + 10 * 60_000).toISOString(), opensAt: new Date(Date.now() - 20 * 60_000).toISOString(),
    host: me, access: 'INVITED', consentRequired: true, timezone: 'Asia/Ho_Chi_Minh', expectedDurationMinutes: 60, termsVersion: 2,
    llmMode: 'INTERNAL', focusPolicy: { enabled: false, level: 'MEDIUM', cameraEnabled: false }, myRole: 'HOST', myStatus: 'INVITED',
    invitees: [{ userId: me.userId, displayName: me.displayName, role: 'HOST', status: 'INVITED' }, { ...other, role: 'PARTICIPANT', status: 'INVITED' }], version: 3,
  }
})

it('SCR-08 lọc theo tab, nhóm, tiêu đề; đổi sang lịch tháng thì hỏi theo khoảng ngày', async () => {
  const app = openApp('/meetings', backend)
  expect(await screen.findByRole('link', { name: 'Họp tuần' })).toHaveAttribute('href', '/meetings/m1')
  expect(screen.getByText('Cần đồng ý điều khoản')).toBeInTheDocument()
  expect(screen.getByRole('tab', { name: 'Tất cả' })).toHaveAttribute('aria-selected', 'true')
  expect(app.sent('GET', '/meetings/me')[0]!.query.getAll('status')).toEqual([])
  expect(app.sent('GET', '/meetings/me')[0]!.query.get('sort')).toBe('scheduledStartAt,desc')
  await app.user.click(screen.getByRole('tab', { name: 'Sắp tới' }))
  await waitFor(() => expect(app.sent('GET', '/meetings/me').at(-1)!.query.getAll('status')).toEqual(['SCHEDULED']))
  await app.user.click(screen.getByRole('tab', { name: 'Đang diễn ra' }))
  await waitFor(() => expect(app.sent('GET', '/meetings/me').at(-1)!.query.getAll('status')).toEqual(['LIVE', 'PAUSED']))
  await app.user.selectOptions(screen.getByRole('combobox', { name: 'Lọc theo nhóm' }), 't1')
  await app.user.type(screen.getByRole('searchbox'), 'tuần')
  await waitFor(() => expect(app.sent('GET', '/meetings/me').at(-1)!.query.get('q')).toBe('tuần'))
  expect(app.sent('GET', '/meetings/me').at(-1)!.query.get('teamId')).toBe('t1')
  await app.user.click(screen.getByRole('button', { name: 'Tháng' }))
  expect(await screen.findByRole('link', { name: /Họp tuần/ })).toBeInTheDocument()
  expect(app.sent('GET', '/meetings/me').at(-1)!.query.get('from')).toBeTruthy()
  expect(app.unexpected).toEqual([])
})

it('SCR-09 điền sẵn theo nhóm, chặn nhập sai, họp ngay thì không gửi giờ và mở phòng chờ', async () => {
  const app = openApp('/meetings/new', backend)
  const title = await screen.findByLabelText('Tiêu đề')
  expect(screen.getByRole('checkbox', { name: 'Minh' })).toBeChecked()
  expect(screen.getByLabelText('Mức nhắc')).toHaveValue('STRICT')
  expect(screen.getByRole('checkbox', { name: /Dùng camera/ })).toBeDisabled()
  await app.user.type(title, 'ab')
  await app.user.click(screen.getByRole('button', { name: 'Lên lịch' }))
  expect(await screen.findByText('Tiêu đề cần từ 3 đến 200 ký tự.')).toBeInTheDocument()
  expect(app.sent('POST', '/meetings')).toHaveLength(0)
  await app.user.type(title, 'c')
  await app.user.type(screen.getByLabelText('Chương trình họp (tùy chọn)'), 'Điểm việc\n\nChốt hạn')
  await app.user.click(screen.getByRole('button', { name: 'Họp ngay' }))
  await waitFor(() => expect(app.router.state.location.pathname).toBe('/meetings/m1/lobby'))
  const [call] = app.sent('POST', '/meetings')
  expect(call!.body).toMatchObject({ title: 'abc', agenda: ['Điểm việc', 'Chốt hạn'], inviteeIds: [other.userId],
    focusPolicy: { enabled: true, level: 'STRICT', cameraEnabled: false } })
  expect(call!.body).not.toHaveProperty('scheduledStartAt')
  expect(call!.headers.get('Idempotency-Key')).toBeTruthy()
})

it('sửa cuộc họp gửi version, không gửi lại giờ khi giờ không đổi', async () => {
  const app = openApp('/meetings/m1/edit', backend)
  const title = await screen.findByLabelText('Tiêu đề')
  await app.user.clear(title)
  await app.user.type(title, 'Họp tuần 2')
  await app.user.click(screen.getByRole('button', { name: 'Lưu' }))
  expect(await screen.findByRole('heading', { name: 'Họp tuần 2' })).toBeInTheDocument()
  const { body } = app.sent('PATCH', '/meetings/m1')[0]!
  expect(body).toMatchObject({ title: 'Họp tuần 2', version: 3 })
  expect(body).not.toHaveProperty('scheduledStartAt')
})

it('chủ trì hủy cuộc họp kèm lý do', async () => {
  const app = openApp('/meetings/m1', backend)
  await app.user.click(await screen.findByRole('button', { name: 'Hủy cuộc họp' }))
  const dialog = within(await screen.findByRole('dialog'))
  await app.user.type(dialog.getByLabelText('Lý do (tùy chọn)'), 'Trùng lịch')
  await app.user.click(dialog.getByRole('button', { name: 'Hủy cuộc họp' }))
  expect(await screen.findByText('Đã hủy')).toBeInTheDocument()
  expect(app.sent('POST', '/meetings/m1/cancel')[0]!.body).toEqual({ reason: 'Trùng lịch' })
})

it('từ phòng chờ tới kết thúc: đồng ý điều khoản, vào phòng, bắt đầu, đánh dấu, kết thúc', async () => {
  const bridge = installFakeAuthBridge()
  try {
    const app = openApp('/meetings/m1/lobby', backend)
    await screen.findByText('Cuộc họp được ghi âm.')
    expect(screen.queryByRole('button', { name: 'Vào phòng' })).not.toBeInTheDocument()
    await app.user.click(screen.getByRole('button', { name: 'Tôi đồng ý' }))
    expect(app.sent('POST', '/meetings/m1/consent')[0]!.body).toMatchObject({ termsVersion: 2 })
    await app.user.click(await screen.findByRole('button', { name: 'Vào phòng' }))
    await waitFor(() => expect(app.router.state.location.pathname).toBe('/meetings/m1/live'))
    expect(currentRoom.get()).toMatchObject({ meetingId: 'm1' })
    expect(bridge.app.setQuitGuard).toHaveBeenLastCalledWith({ inMeeting: true })
    meeting = { ...meeting, consentRequired: false }
    await app.user.click(await screen.findByRole('button', { name: 'Bắt đầu' }))
    const note = await screen.findByLabelText('Ghi chú cho mốc đánh dấu')
    await waitFor(() => expect(note).toBeEnabled())
    await app.user.type(note, 'Chốt giá')
    await app.user.keyboard('{Control>}{Shift>}b{/Shift}{/Control}')
    expect(await screen.findByText('Chốt giá')).toBeInTheDocument()
    expect(app.sent('POST', '/meetings/m1/bookmarks')[0]!.body).toEqual({ note: 'Chốt giá' })

    await act(() => app.router.navigate('/teams'))
    expect(screen.getByRole('link', { name: /Đang trong phòng Họp tuần/ })).toHaveAttribute('href', '/meetings/m1/live')
    await act(() => app.router.navigate('/meetings/m1/live'))

    await app.user.click(await screen.findByRole('button', { name: 'Tạm dừng ghi' }))
    expect(await screen.findByText(/^Đang tạm dừng ghi âm/)).toBeInTheDocument()
    await app.user.click(screen.getByRole('button', { name: 'Kết thúc cuộc họp' }))
    await app.user.click(within(await screen.findByRole('dialog')).getByRole('button', { name: 'Kết thúc' }))
    expect(await screen.findByRole('heading', { name: 'Cuộc họp đã kết thúc' })).toBeInTheDocument()
    expect(currentRoom.get()).toBeNull()
    expect(bridge.app.setQuitGuard).toHaveBeenLastCalledWith({ inMeeting: false })
    expect(app.unexpected).toEqual([])
  } finally {
    removeFakeAuthBridge()
  }
})

it('không đồng ý thì không vào phòng; chưa tới giờ mở thì nút vào phòng bị khóa', async () => {
  meeting = { ...meeting, opensAt: new Date(Date.now() + 60 * 60_000).toISOString() }
  const app = openApp('/meetings/m1/lobby', backend)
  await app.user.click(await screen.findByRole('button', { name: 'Không đồng ý' }))
  expect(screen.getByText('Bạn đã chọn không đồng ý')).toBeInTheDocument()
  expect(app.sent('POST', '/meetings/m1/consent')).toHaveLength(0)
  await app.user.click(screen.getByRole('button', { name: 'Đọc lại điều khoản' }))
  await app.user.click(screen.getByRole('button', { name: 'Tôi đồng ý' }))
  expect(await screen.findByRole('button', { name: 'Vào phòng' })).toBeDisabled()
  expect(screen.getByText(/^Phòng mở lúc/)).toBeInTheDocument()
})

it('điều khoản vừa đổi thì hiện lại điều khoản mới', async () => {
  agreed = true
  const app = openApp('/meetings/m1/lobby', (call) => {
    if (call.path !== '/meetings/m1/join') return backend(call)
    agreed = false
    return failWith(409, 'CONSENT_REQUIRED')
  })
  await app.user.click(await screen.findByRole('button', { name: 'Vào phòng' }))
  expect(await screen.findByRole('button', { name: 'Tôi đồng ý' })).toBeInTheDocument()
  expect(currentRoom.get()).toBeNull()
})

it('đăng xuất giữa họp thì hỏi lại rồi rời phòng', async () => {
  meeting = { ...meeting, status: 'LIVE', startedAt: new Date().toISOString(), myStatus: 'JOINED', consentRequired: false }
  const bridge = installFakeAuthBridge()
  try {
    const app = openApp('/meetings/m1/live', backend)
    await screen.findByRole('button', { name: 'Rời phòng' })
    await app.user.click(screen.getByRole('button', { name: /Tài khoản/ }))
    await app.user.click(await screen.findByRole('menuitem', { name: 'Đăng xuất' }))
    expect(bridge.bridge.logout).not.toHaveBeenCalled()
    await app.user.click(within(await screen.findByRole('dialog')).getByRole('button', { name: 'Rời phòng và đăng xuất' }))
    await waitFor(() => expect(bridge.bridge.logout).toHaveBeenCalled())
    expect(app.sent('POST', '/meetings/m1/leave')).toHaveLength(1)
    expect(currentRoom.get()).toBeNull()
  } finally {
    removeFakeAuthBridge()
  }
})
