import { act, screen, waitFor, within } from '@testing-library/react'
import { beforeEach, expect, it, vi } from 'vitest'
import type { MinutesContent, MinutesView } from '@/lib/api/minutes'
import { installFakeAuthBridge, removeFakeAuthBridge } from '@/test/fake-auth-bridge'
import { failWith, openApp, pageOf, type Call } from '@/test/open-app'

// SCR-13 (UC-SUM-02 đến UC-SUM-06).

vi.mock('@/lib/realtime/connection', () => ({
  bindRealtimeToSession: () => undefined,
  realtime: { status: { get: () => 'connected', subscribe: () => () => undefined }, subscribe: () => () => undefined },
}))

const content: MinutesContent = {
  overview: 'Nhóm chốt lịch demo.',
  topics: [{ title: 'Demo', points: [{ text: 'Demo vào thứ Sáu', evidence: ['s1'] }] }],
  decisions: [{ text: 'Dùng Groq', evidence: ['s2'] }],
  openIssues: [{ text: 'Chưa có máy chiếu' }],
}
let view: MinutesView
let role: 'HOST' | 'PARTICIPANT' | null
let pending: number | null

function backend({ method, path, body }: Call): unknown {
  if (path === '/meetings/m1') return role ? { meetingId: 'm1', teamId: 't1', teamName: 'Nhóm', title: 'Họp tuần', status: 'ENDED', myRole: role } : failWith(404, 'NOT_FOUND')
  if (path === '/meetings/m1/minutes' && method === 'GET') return view
  if (path === '/meetings/m1/minutes' && method === 'PUT') {
    if (body?.baseVersionNumber !== view.latestVersionNumber) return failWith(409, 'CONCURRENT_UPDATE')
    const next = view.latestVersionNumber! + 1
    return (view = { ...view, latestVersionNumber: next, minutes: { ...view.minutes!, versionNumber: next, content: body!.content as MinutesContent, source: 'HOST', aiGenerated: false } })
  }
  if (path === '/meetings/m1/minutes/versions') return [{ versionNumber: 2, source: 'AI', createdAt: '2026-12-22T01:00:00Z' }, { versionNumber: 1, source: 'AI', createdAt: '2026-12-22T00:00:00Z' }]
  if (path === '/meetings/m1/minutes/versions/1') return { versionNumber: 1, source: 'AI', createdAt: '2026-12-22T00:00:00Z', aiGenerated: true, content: { ...content, overview: 'Bản đầu tiên' } }
  if (path === '/meetings/m1/minutes/publish') return (view = { ...view, status: 'PUBLISHED', canEdit: false, publishedVersionNumber: view.latestVersionNumber })
  if (path === '/meetings/m1/minutes/regenerate') return { status: 'PENDING' }
  if (path === '/meetings/m1/minutes/export') return new Response('noi dung', { headers: { 'Content-Disposition': "attachment; filename*=UTF-8''2026-12-22-H%E1%BB%8Dp.docx" } })
  if (path === '/tasks') return pageOf([])
  if (path === '/tasks/suggestions') return pending === null ? failWith(503, 'SERVICE_UNAVAILABLE') : { pendingCount: pending, items: [] }
  return undefined
}

beforeEach(() => {
  role = 'HOST'
  pending = 0
  view = {
    meetingId: 'm1', status: 'DRAFT', latestVersionNumber: 2, publishedVersionNumber: null, canEdit: true, regenerateRemaining: 5, transcriptAvailable: true,
    processing: { status: 'COMPLETED' }, minutes: { versionNumber: 2, source: 'AI', createdAt: '2026-12-22T01:00:00Z', aiGenerated: true, content },
  }
})

it('hiện nội dung, nhãn AI, bằng chứng mở đúng đoạn; xem phiên bản cũ', async () => {
  const app = openApp('/meetings/m1/minutes', backend)
  expect(await screen.findByText('Nhóm chốt lịch demo.')).toBeInTheDocument()
  expect(screen.getByText('Do AI tạo')).toBeInTheDocument()
  expect(screen.getAllByRole('link', { name: /^Xem bằng chứng/ }).map((link) => link.getAttribute('href')))
    .toEqual(['/meetings/m1?segmentId=s2', '/meetings/m1?segmentId=s1'])
  await app.user.click(await screen.findByRole('button', { name: /Phiên bản 1/ }))
  expect(await screen.findByText('Bản đầu tiên')).toBeInTheDocument()
  await app.user.click(screen.getByRole('button', { name: 'Về bản mới nhất' }))
  expect(screen.getByText('Nhóm chốt lịch demo.')).toBeInTheDocument()
  expect(app.unexpected).toEqual([])
})

it('phiên âm hết hạn thì bằng chứng tắt và không tạo lại được', async () => {
  view = { ...view, transcriptAvailable: false }
  openApp('/meetings/m1/minutes', backend)
  expect(await screen.findAllByLabelText('Phiên âm đã hết thời gian lưu')).toHaveLength(2)
  expect(await screen.findByRole('button', { name: 'Tạo lại bằng AI' })).toBeDisabled()
})

it('người không được mời chỉ đọc bản phát hành, không có nút sửa, không mở được phiên âm', async () => {
  role = null
  view = { ...view, status: 'PUBLISHED', canEdit: false, latestVersionNumber: null }
  const app = openApp('/meetings/m1/minutes', backend)
  expect(await screen.findByText('Dùng Groq')).toBeInTheDocument()
  expect(screen.queryByRole('link', { name: /bằng chứng/ })).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Sửa' })).not.toBeInTheDocument()
  expect(app.sent('GET', '/meetings/m1/minutes/versions')).toHaveLength(0)
})

it('sửa, giữ nháp khi chuyển màn hình, gặp phiên bản mới thì chọn phần rồi lưu', async () => {
  const app = openApp('/meetings/m1/minutes', backend)
  await app.user.click(await screen.findByRole('button', { name: 'Sửa' }))
  await app.user.click(screen.getByRole('button', { name: 'Thêm quyết định' }))
  await app.user.type(screen.getByLabelText('Quyết định 2'), 'Họp lại thứ Hai')
  await app.user.click(screen.getByRole('button', { name: 'Đưa quyết định 2 lên' }))
  await act(() => app.router.navigate('/notifications'))
  await act(() => app.router.navigate('/meetings/m1/minutes'))
  expect(await screen.findByLabelText('Quyết định 1')).toHaveValue('Họp lại thứ Hai')

  view = { ...view, latestVersionNumber: 3, minutes: { ...view.minutes!, versionNumber: 3, content: { ...content, overview: 'AI viết lại' } } }
  await app.user.click(screen.getByRole('button', { name: 'Lưu biên bản' }))
  await app.user.click(await screen.findByRole('button', { name: 'Lấy phần Tóm tắt của phiên bản mới' }))
  expect(screen.getByRole('textbox', { name: 'Tóm tắt' })).toHaveValue('AI viết lại')
  await app.user.click(screen.getByRole('button', { name: 'Lưu biên bản' }))
  expect(await screen.findByText('Họp lại thứ Hai')).toBeInTheDocument()
  const saved = app.sent('PUT', '/meetings/m1/minutes').at(-1)!.body!
  expect(saved.baseVersionNumber).toBe(3)
  expect(saved.content).toMatchObject({ overview: 'AI viết lại', decisions: [{ text: 'Họp lại thứ Hai' }, { text: 'Dùng Groq', evidence: ['s2'] }] })
  expect(JSON.stringify(saved.content)).not.toContain('"key"')
  expect(screen.queryByText('Do AI tạo')).not.toBeInTheDocument()
})

it.each([[2, true], [null, false]])('phát hành: còn %s việc chưa duyệt thì cảnh báo, task-service lỗi vẫn phát hành được', async (count, warned) => {
  pending = count
  const app = openApp('/meetings/m1/minutes', backend)
  await app.user.click(await screen.findByRole('button', { name: 'Phát hành' }))
  const dialog = within(await screen.findByRole('dialog'))
  expect(dialog.queryByText(/Còn 2 việc chưa duyệt/) !== null).toBe(warned)
  await app.user.click(dialog.getByRole('button', { name: 'Phát hành' }))
  expect(await screen.findByText('Đã phát hành')).toBeInTheDocument()
  expect(app.sent('POST', '/meetings/m1/minutes/publish')[0]!.body).toEqual({ versionNumber: 2 })
  expect(screen.getByRole('button', { name: 'Mở lại để sửa' })).toBeInTheDocument()
})

it('tạo lại bằng AI mặc định không tìm lại công việc và hiện tiến độ', async () => {
  const app = openApp('/meetings/m1/minutes', backend)
  await app.user.click(await screen.findByRole('button', { name: 'Tạo lại bằng AI' }))
  await app.user.click(within(await screen.findByRole('dialog')).getByRole('button', { name: 'Tạo lại' }))
  expect(await screen.findByText('Chờ AI xử lý…')).toBeInTheDocument()
  expect(app.sent('POST', '/meetings/m1/minutes/regenerate')[0]!.body).toEqual({ reextractTasks: false })
})

it('xuất Word qua hộp thoại lưu của Windows với tên server đặt', async () => {
  const bridge = installFakeAuthBridge()
  try {
    const app = openApp('/meetings/m1/minutes', backend)
    await app.user.click(await screen.findByRole('button', { name: 'Xuất' }))
    await app.user.click(await screen.findByRole('menuitem', { name: 'Word (.docx)' }))
    await waitFor(() => expect(bridge.file.save).toHaveBeenCalledOnce())
    const saved = bridge.file.save.mock.calls[0]![0]
    expect(saved.suggestedName).toBe('2026-12-22-Họp.docx')
    expect(saved.bytes.byteLength).toBe(8)
    expect(app.sent('GET', '/meetings/m1/minutes/export')[0]!.query.toString()).toBe('format=docx&versionNumber=2')
  } finally {
    removeFakeAuthBridge()
  }
})

it('job xong trước khi biên bản tới thì tự tải lại, lần đầu hỏng thì tìm lại cả công việc', async () => {
  view = { meetingId: 'm1', status: null, latestVersionNumber: null, canEdit: false, regenerateRemaining: 5, transcriptAvailable: true, processing: { status: 'FAILED', failureReason: 'LLM_UNAVAILABLE' } } as unknown as MinutesView
  const app = openApp('/meetings/m1/minutes', backend)
  await app.user.click(await screen.findByRole('button', { name: 'Tạo lại bằng AI' }))
  view = { ...view, processing: { status: 'COMPLETED' } } as MinutesView
  const confirm = within(await screen.findByRole('dialog')).getByRole('button', { name: 'Tạo lại' })
  // Bật đồng hồ giả trước khi gửi, để bộ hẹn giờ tải lại được đặt sau đó cũng chạy theo đồng hồ này.
  vi.useFakeTimers({ shouldAdvanceTime: true })
  try {
    await app.user.click(confirm)
    await waitFor(() => expect(app.sent('POST', '/meetings/m1/minutes/regenerate')[0]?.body).toEqual({ reextractTasks: true }))
    await act(() => vi.advanceTimersByTimeAsync(8100))
    expect(await screen.findByText('Chưa có biên bản')).toBeInTheDocument()
    view = { ...view, status: 'DRAFT', latestVersionNumber: 1, canEdit: true, minutes: { versionNumber: 1, source: 'AI', createdAt: '2026-12-22T01:00:00Z', aiGenerated: true, content } } as MinutesView
    await act(() => vi.advanceTimersByTimeAsync(8100))
    expect(await screen.findByText('Nhóm chốt lịch demo.')).toBeInTheDocument()
  } finally {
    vi.useRealTimers()
  }
})

it('quay lại đúng nơi đã mở biên bản: danh sách cuộc họp hoặc phiên âm', async () => {
  const ended = { meetingId: 'm1', teamId: 't1', teamName: 'Nhóm', title: 'Họp tuần', status: 'ENDED', access: 'INVITED', myRole: 'HOST',
    host: { userId: 'u1', displayName: 'Duy' }, timezone: 'Asia/Ho_Chi_Minh', startedAt: '2026-12-22T01:00:00Z', minutesStatus: 'DRAFT' }
  const app = openApp('/meetings?tab=ended&team=t1', (call) => {
    if (call.path === '/teams') return [{ teamId: 't1', name: 'Nhóm', myRole: 'OWNER', memberCount: 2 }]
    if (call.path === '/meetings/me') return pageOf([ended])
    if (call.path === '/transcripts/m1/segments') return { segments: [], hasMore: false }
    if (call.path === '/transcripts/m1/speakers' || call.path === '/meetings/m1/bookmarks') return []
    return backend(call)
  })
  await app.user.click(await screen.findByRole('link', { name: 'Biên bản' }))
  await screen.findByText('Nhóm chốt lịch demo.')
  const main = within(screen.getByRole('main'))
  expect(main.queryByRole('link', { name: 'Phiên âm cuộc họp' })).not.toBeInTheDocument()
  await app.user.click(main.getByRole('link', { name: 'Cuộc họp' }))
  await waitFor(() => expect(app.router.state.location).toMatchObject({ pathname: '/meetings', search: '?tab=ended&team=t1' }))

  await app.user.click(await screen.findByRole('link', { name: 'Phiên âm' }))
  await app.user.click(await screen.findByRole('link', { name: 'Biên bản' }))
  await app.user.click(await screen.findByRole('link', { name: 'Phiên âm cuộc họp' }))
  await waitFor(() => expect(app.router.state.location.pathname).toBe('/meetings/m1'))
})

it('mở biên bản từ thông báo thì quay lại danh sách cuộc họp đã kết thúc', async () => {
  openApp('/meetings/m1/minutes', backend)
  await screen.findByText('Nhóm chốt lịch demo.')
  expect(within(screen.getByRole('main')).getByRole('link', { name: 'Cuộc họp' })).toHaveAttribute('href', '/meetings?tab=ended')
})
