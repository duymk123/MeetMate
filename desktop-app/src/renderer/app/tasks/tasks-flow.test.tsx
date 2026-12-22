import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { beforeEach, expect, it, vi } from 'vitest'
import type { TaskDetail } from '@/lib/api/tasks'
import { actionBetween } from '@/lib/tasks/labels'
import { failWith, openApp, pageOf, type Call } from '@/test/open-app'
import { TEST_USERS } from '@/test/users'

// SCR-14, SCR-15 (UC-TASK-02 đến UC-TASK-06, UC-TASK-08).

vi.mock('@/lib/realtime/connection', () => ({
  bindRealtimeToSession: () => undefined,
  realtime: { status: { get: () => 'connected', subscribe: () => () => undefined }, subscribe: () => () => undefined },
}))

const me = TEST_USERS.user
const minh = { userId: 'u-minh', displayName: 'Minh' }
let task: TaskDetail
let suggestions: TaskDetail[]

const make = (change: Partial<TaskDetail>): TaskDetail => ({
  taskId: 'k1', teamId: 't1', teamName: 'Nhóm MeetMate', title: 'Viết báo cáo', status: 'OPEN', priority: 'HIGH', assignee: me, dueAt: '2026-12-20T03:00:00Z',
  overdue: true, version: 4, createdAt: '2026-12-19T03:00:00Z', permissions: { canEdit: true, canChangeStatus: true, canCancel: true, canReview: true }, ...change,
})

function backend({ method, path, body }: Call): unknown {
  if (path === '/teams') return [{ teamId: 't1', name: 'Nhóm MeetMate', myRole: 'OWNER', memberCount: 2 }]
  if (path === '/teams/t1/members') return [{ ...me, role: 'OWNER', joinedAt: '' }, { ...minh, role: 'MEMBER', joinedAt: '' }]
  if (path === '/meetings/m1') return { meetingId: 'm1', teamId: 't1', title: 'Họp tuần', status: 'ENDED', myRole: 'HOST' }
  if (path === '/tasks/me' || (path === '/tasks' && method === 'GET')) return pageOf([task])
  if (path === '/tasks' && method === 'POST') return Response.json(task, { status: 201 })
  if (path === '/tasks/k1') {
    if (method === 'PATCH') task = { ...task, ...(body as Partial<TaskDetail>), assignee: null, version: 5 }
    return task
  }
  if (path === '/tasks/k1/history') return [{ entryId: 'h1', kind: 'STATUS_CHANGED', field: 'status', oldValue: 'OPEN', newValue: 'IN_PROGRESS', changedBy: minh, changedAt: '2026-12-20T03:00:00Z' }]
  if (path === '/tasks/k1/notes') return { entryId: 'h2', kind: 'NOTE', note: body?.note, changedAt: '2026-12-20T04:00:00Z' }
  if (path === '/tasks/k1/start') return (task = { ...task, status: 'IN_PROGRESS', version: 5 })
  if (path === '/tasks/k1/complete') return failWith(409, 'CONCURRENT_UPDATE')
  if (path === '/tasks/suggestions') return { pendingCount: suggestions.length, items: suggestions }
  if (path === '/tasks/suggestions/review') {
    const decisions = body!.decisions as { taskId: string; action: string }[]
    suggestions = suggestions.filter((item) => item.taskId === 's3')
    return { results: decisions.map(({ taskId, action }) => taskId === 's3' ? { taskId, outcome: 'FAILED', errorCode: 'ASSIGNEE_NOT_TEAM_MEMBER' }
      : { taskId, outcome: action === 'ACCEPT' ? 'ACCEPTED' : 'REJECTED' }) }
  }
  return undefined
}

beforeEach(() => {
  task = make({})
  const source = { meetingId: 'm1', meetingTitle: 'Họp tuần', segmentIds: ['seg'], quote: 'Minh viết báo cáo nhé', confidence: 0.8 }
  suggestions = ['s1', 's2', 's3'].map((taskId, index) => make({ taskId, title: 'Gợi ý ' + (index + 1), status: 'SUGGESTED', version: index, source }))
})

it('chỉ cho chuyển trạng thái theo máy trạng thái', () => {
  expect(actionBetween('OPEN', 'IN_PROGRESS')).toBe('start')
  expect(actionBetween('OPEN', 'DONE')).toBeNull()
  expect(actionBetween('DONE', 'OPEN')).toBeNull()
  expect(actionBetween('DONE', 'IN_PROGRESS')).toBe('reopen')
})

it('SCR-15 mở việc của tôi; Kanban chỉ nhận thẻ ở cột hợp lệ', async () => {
  const app = openApp('/tasks', backend)
  expect(await screen.findByRole('link', { name: 'Viết báo cáo' })).toHaveAttribute('href', '/tasks/k1')
  expect(screen.getByText('Quá hạn', { selector: 'span' })).toBeInTheDocument()
  expect(app.sent('GET', '/tasks/me')[0]!.query.getAll('status')).toEqual(['OPEN', 'IN_PROGRESS'])
  await app.user.click(screen.getByRole('tab', { name: 'Việc của nhóm' }))
  const column = (name: string) => screen.getByRole('region', { name })
  await screen.findByRole('region', { name: 'Cần làm' })
  const card = await within(column('Cần làm')).findByRole('listitem')
  fireEvent.dragStart(card)
  fireEvent.drop(column('Đã xong'))
  expect(app.calls.some((call) => call.method === 'POST')).toBe(false)
  fireEvent.dragStart(within(column('Cần làm')).getByRole('listitem'))
  fireEvent.drop(column('Đang làm'))
  await waitFor(() => expect(within(column('Đang làm')).getByText('Viết báo cáo')).toBeInTheDocument())
  expect(app.sent('POST', '/tasks/k1/start')[0]!.body).toEqual({ version: 4 })
  await app.user.selectOptions(screen.getByRole('combobox', { name: 'Người phụ trách' }), 'none')
  await waitFor(() => expect(app.sent('GET', '/tasks').at(-1)!.query.get('unassigned')).toBe('true'))
  expect(app.unexpected).toEqual([])
})

it('chi tiết: bắt đầu, ghi chú, lịch sử, sửa giữ nguyên hạn khi không đổi', async () => {
  const app = openApp('/tasks/k1', backend)
  expect(await screen.findByText(/đổi trạng thái từ cần làm sang đang làm/)).toBeInTheDocument()
  await app.user.click(screen.getByRole('button', { name: 'Bắt đầu' }))
  await app.user.click(await screen.findByRole('button', { name: 'Hoàn thành' }))
  expect(await screen.findByText(/vừa được người khác thay đổi/)).toBeInTheDocument()
  await app.user.type(screen.getByLabelText('Ghi chú tiến độ'), 'Xong nửa')
  await app.user.click(screen.getByRole('button', { name: 'Thêm ghi chú' }))
  await waitFor(() => expect(app.sent('POST', '/tasks/k1/notes')[0]!.body).toEqual({ note: 'Xong nửa' }))
  await app.user.click(screen.getByRole('button', { name: 'Sửa' }))
  await app.user.selectOptions(screen.getByLabelText('Người phụ trách'), '')
  await app.user.click(screen.getByRole('button', { name: 'Lưu' }))
  await waitFor(() => expect(app.sent('PATCH', '/tasks/k1')[0]!.body).toEqual({
    title: 'Viết báo cáo', description: null, assigneeId: null, dueAt: '2026-12-20T03:00:00Z', priority: 'HIGH', version: 5,
  }))
})

it('SCR-14 duyệt: loại, sửa rồi chấp nhận, chấp nhận phần còn lại; việc lỗi được giữ lại', async () => {
  const app = openApp('/meetings/m1/task-suggestions', backend)
  const decide = async (name: string) => within(await screen.findByRole('group', { name: 'Quyết định cho việc ' + name }))
  await app.user.click((await decide('Gợi ý 1')).getByRole('button', { name: 'Loại bỏ' }))
  await waitFor(() => expect(app.sent('GET', '/teams/t1/members')).toHaveLength(1))
  await app.user.click((await decide('Gợi ý 2')).getByRole('button', { name: 'Sửa rồi chấp nhận' }))
  const assignee = await screen.findByLabelText('Người phụ trách')
  await within(assignee).findByRole('option', { name: 'Minh' })
  await app.user.selectOptions(assignee, 'u-minh')
  await app.user.click(screen.getByRole('button', { name: 'Chấp nhận với nội dung này' }))
  await app.user.click(screen.getByRole('button', { name: 'Chấp nhận tất cả' }))
  await app.user.click(screen.getByRole('button', { name: 'Lưu các lựa chọn' }))
  expect(await screen.findByText('Người phụ trách không còn trong nhóm. Hãy chọn người khác.')).toBeInTheDocument()
  expect(screen.queryByText('Gợi ý 1')).not.toBeInTheDocument()
  const { decisions } = app.sent('POST', '/tasks/suggestions/review')[0]!.body as { decisions: object[] }
  expect(decisions).toMatchObject([{ taskId: 's1', action: 'REJECT', version: 0 },
    { taskId: 's2', action: 'ACCEPT', version: 1, edits: { assigneeId: 'u-minh' } }, { taskId: 's3', action: 'ACCEPT', version: 2 }])
  expect(app.unexpected).toEqual([])
})

it('thêm việc AI bỏ sót gắn với cuộc họp', async () => {
  const app = openApp('/tasks/new?team=t1&meeting=m1', backend)
  await app.user.type(await screen.findByLabelText('Tên việc'), 'Mua máy chiếu')
  await app.user.click(screen.getByRole('button', { name: 'Tạo' }))
  await waitFor(() => expect(app.router.state.location.pathname).toBe('/tasks/k1'))
  expect(app.sent('POST', '/tasks')[0]!.body).toMatchObject({ title: 'Mua máy chiếu', teamId: 't1', meetingId: 'm1', assigneeId: null })
})
