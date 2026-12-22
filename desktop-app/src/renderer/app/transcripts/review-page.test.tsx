import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { Providers } from '@/app/providers'
import { clearAccessToken, setAccessToken } from '@/lib/auth/access-token'
import { ReviewPage } from './review-page'
import { TeamTranscriptSearch } from './search'

const first = {
  segmentId: 's1', startMs: 1000, endMs: 1700, text: 'Câu đầu', confidence: 0.6, lowConfidence: true,
  speaker: { speakerKey: 'user:a', displayName: 'Nam' }, audioAvailable: true,
}
const second = { ...first, segmentId: 's2', startMs: 3000, endMs: 4000, text: 'Câu sau',
  speaker: { speakerKey: 'label:SPEAKER_1', displayName: 'Người nói 1' } }
const writeText = vi.fn(async () => undefined)
let status = 'ENDED'
let issue = ''
const get = vi.fn(async (url: URL) => {
  const path = url.pathname
  if (path.endsWith('/search')) {
    const matches = url.searchParams.get('q') === 'cau' ? [first, second].map(line => ({
      ...line, highlights: [{ start: 0, end: 3 }],
    })) : []
    if (path.endsWith('/m/search')) return Response.json({ total: matches.length, matches })
    const page = Number(url.searchParams.get('page'))
    return Response.json({
      content: [{ meetingId: 'm', title: 'Họp ' + (page + 1), startedAt: '2026-12-19T02:00:00Z', total: 2, matches }],
      page: { totalElements: 2, totalPages: 2, number: page, size: 1 },
    })
  }
  if (path.endsWith('/minutes')) return Response.json({ processing })
  if (path.endsWith('/meetings/m')) return Response.json({ title: 'Họp tuần', status, pauses: [{ pausedAtMs: 2000, resumedAtMs: 2500 }] })
  if (path.endsWith('/bookmarks')) return Response.json([{ bookmarkId: 'b', offsetMs: 500, note: 'Mở đầu' }])
  if (path.endsWith('/speakers')) return Response.json([{ label: 'SPEAKER_1', displayName: 'Hà' }])
  if (path.endsWith('/audio')) {
    if (issue === 'AUDIO_EXPIRED') return Response.json({ code: issue, deletedAt: '2026-01-01T00:00:00Z' }, { status: 410 })
    return Response.json({ url: 'https://files.example.test/clip.wav', contentType: 'audio/wav', expiresAt: '2030-01-01T00:00:00Z' })
  }
  if (issue) return Response.json({ code: issue }, { status: issue === 'NOT_FOUND' ? 404 : 410 })
  return Response.json(url.searchParams.get('fromMs') === '0'
    ? { segments: [first], hasMore: true, nextFromMs: 3000 }
    : { segments: [second], hasMore: false })
})

let processing: { status: string; failureReason?: string }
beforeEach(() => {
  processing = { status: 'COMPLETED' }
  vi.stubEnv('VITE_API_BASE_URL', 'http://gateway.test')
  setAccessToken({ accessToken: 'test', expiresIn: 3600 })
  vi.stubGlobal('fetch', get)
  vi.stubGlobal('navigator', { ...navigator, clipboard: { writeText } })
  status = 'ENDED'
  issue = ''
})
afterEach(() => {
  vi.unstubAllGlobals()
  vi.unstubAllEnvs()
  vi.clearAllMocks()
  clearAccessToken()
})

function open() {
  render(<Providers><MemoryRouter initialEntries={['/meetings/m?segmentId=s2']}>
    <Routes><Route path="/meetings/:meetingId" element={<ReviewPage />} />
      <Route path="/meetings/:meetingId/lobby" element={<p>Phòng chờ</p>} /></Routes>
  </MemoryRouter></Providers>)
}

it('hiển thị tiến độ tạo tóm tắt khi cuộc họp đã kết thúc', async () => {
  processing = { status: 'SUMMARIZING' }
  open()
  await screen.findByText('Đang tạo tóm tắt')
})

it('giải thích lý do không đủ nội dung và vẫn đọc được phiên âm', async () => {
  processing = { status: 'FAILED', failureReason: 'INSUFFICIENT_CONTENT' }
  open()
  await screen.findByText('Phiên âm chưa đủ 50 từ để tự động tạo tóm tắt.')
  await screen.findByText('Câu đầu')
})

function search(q: string) {
  fireEvent.change(screen.getByRole('searchbox'), { target: { value: q } })
  fireEvent.click(screen.getByRole('button', { name: 'Tìm' }))
}

it('tô đậm đúng dấu tiếng Việt, chuyển kết quả và báo rỗng', async () => {
  open()
  await screen.findByText('Câu đầu')
  search('cau')
  await screen.findByText('1 / 2 đoạn khớp')
  const marks = screen.getAllByText('Câu', { selector: 'mark' })
  expect(marks[0]?.closest('li')).toHaveAttribute('aria-current', 'true')
  fireEvent.click(screen.getByText('Sau'))
  expect(marks[1]?.closest('li')).toHaveAttribute('aria-current', 'true')
  fireEvent.click(screen.getByText('Trước'))
  expect(marks[0]?.closest('li')).toHaveAttribute('aria-current', 'true')
  search('không khớp')
  await screen.findByText('Không tìm thấy đoạn phù hợp.')
  expect(screen.queryByText('Câu', { selector: 'mark' })).toBeNull()
})

it('kiểm tra độ dài, phân trang theo cuộc họp và mở đúng đoạn từ nhóm', async () => {
  render(<Providers><MemoryRouter><TeamTranscriptSearch teamId="team" /></MemoryRouter></Providers>)
  search('a')
  await screen.findByText('Nhập từ 2 đến 100 ký tự.')
  expect(get).not.toHaveBeenCalled()
  search('cau')
  await screen.findByText('Họp 1')
  expect(get.mock.calls[0]?.[0].searchParams.get('teamId')).toBe('team')
  expect(screen.getAllByRole('link')[1]).toHaveAttribute('href', '/meetings/m?segmentId=s2')
  fireEvent.click(screen.getByText('Trang sau'))
  await screen.findByText('Họp 2')
  fireEvent.click(screen.getByLabelText('Xóa tìm kiếm'))
  expect(screen.queryByText('Họp 2')).toBeNull()
})

it('đọc cả hai trang, đánh dấu bằng chứng, lọc và chép toàn bộ dù đang lọc', async () => {
  open()
  expect((await screen.findByText('Câu sau')).closest('li')).toHaveAttribute('aria-current', 'true')
  expect(screen.getByText('Câu đầu')).toHaveClass('text-muted-foreground')
  const rows = within(screen.getByRole('list')).getAllByRole('listitem')
  expect(rows.map(r => r.textContent?.slice(0, 8))).toEqual(['00:00:00', '00:00:01', '00:00:02', '00:00:03'])
  fireEvent.click(screen.getByRole('button', { name: 'Nam' }))
  expect(screen.queryByText('Câu sau')).toBeNull()
  fireEvent.click(screen.getByText('Sao chép toàn bộ'))
  expect(writeText).toHaveBeenCalledWith('[00:00:01] Nam: Câu đầu\n[00:00:03] Hà: Câu sau')
  fireEvent.click(screen.getByRole('button', { name: 'Hà' }))
  expect(screen.getByText('Câu sau')).toBeInTheDocument()
})

it('chỉ xin URL khi bấm nghe và ẩn toàn bộ nút nghe khi audio hết hạn', async () => {
  open()
  const listen = await screen.findByLabelText('Nghe Nam lúc 00:00:01')
  expect(get.mock.calls.some(([url]) => url.pathname.endsWith('/audio'))).toBe(false)
  fireEvent.click(listen)
  expect(await screen.findByLabelText('Audio lúc 00:00:01')).toHaveAttribute('src', 'https://files.example.test/clip.wav')
  expect(get.mock.calls.at(-1)?.[0].pathname).toBe('/api/v1/transcripts/m/segments/s1/audio')
  issue = 'AUDIO_EXPIRED'
  fireEvent.click(screen.getByLabelText('Nghe Hà lúc 00:00:03'))
  await screen.findByText(/Audio đã bị xóa ngày/)
  expect(screen.queryByLabelText(/^Nghe /)).toBeNull()
  expect(screen.getByText('Câu đầu')).toBeInTheDocument()
})

it.each(['NOT_FOUND', 'TRANSCRIPT_EXPIRED'])('không hiện nội dung khi gặp %s', async code => {
  issue = code
  open()
  await waitFor(() => expect(screen.getByRole('alert')).toHaveTextContent(code === 'NOT_FOUND' ? /quyền xem/ : /hết hạn/))
  expect(screen.queryByText('Câu đầu')).toBeNull()
})

it('cuộc họp đang diễn ra thì mở phòng chờ, không tải phiên âm', async () => {
  status = 'LIVE'
  open()
  expect(await screen.findByText('Phòng chờ')).toBeInTheDocument()
  expect(get.mock.calls.every(([url]) => url.pathname === '/api/v1/meetings/m')).toBe(true)
})

function hostReview(conflict = false, draft = true) {
  let edited = false
  let displayName = 'Người nói 1'
  const writes = vi.fn()
  vi.stubGlobal('fetch', async (url: URL, init: RequestInit) => {
    const path = url.pathname
    if (path.endsWith('/meetings/m')) return Response.json({
      title: 'Họp tuần', status: 'ENDED', myRole: 'HOST', myStatus: 'LEFT',
      invitees: [{ userId: 'a', displayName: 'Nam', status: 'LEFT' },
        { userId: 'b', displayName: 'Đã rời nhóm', status: 'REMOVED' }],
    })
    if (path.endsWith('/minutes')) return Response.json({ status: draft ? 'DRAFT' : 'PUBLISHED', processing })
    const line = { ...second, version: edited ? 4 : 3, edited, text: edited ? 'Câu đã cập nhật' : second.text,
      speaker: edited ? first.speaker : second.speaker }
    const label = { label: 'SPEAKER_1', displayName, version: 5, segmentCount: edited ? 0 : 1,
      samples: edited ? [] : [line] }
    if (init.method === 'PATCH' || init.method === 'PUT') {
      const body = JSON.parse(String(init.body))
      writes(init.method, path, body)
      if (conflict) return Response.json({ code: 'CONCURRENT_UPDATE' }, { status: 409 })
      if (init.method === 'PATCH') {
        edited = true
        return Response.json({ ...line, text: body.text, version: 4, edited: true })
      }
      displayName = body.guestName
      return Response.json({ ...label, displayName, version: 6 })
    }
    if (path.endsWith('/speakers')) return Response.json([label])
    if (path.endsWith('/segments')) return Response.json({ segments: [line], hasMore: false })
    return get(url)
  })
  open()
  return writes
}

it('người xem không có thao tác sửa hay gán tên', async () => {
  open()
  await screen.findByText('Câu đầu')
  expect(screen.queryByLabelText(/Sửa đoạn lúc/)).toBeNull()
  expect(screen.queryByText('Gán người nói')).toBeNull()
})

it('chủ trì sửa riêng nội dung và người nói, gợi ý tạo lại bản nháp', async () => {
  const writes = hostReview()
  fireEvent.click(await screen.findByLabelText('Sửa đoạn lúc 00:00:03'))
  fireEvent.change(screen.getByLabelText('Nội dung phiên âm'), { target: { value: 'Câu đã cập nhật' } })
  expect(screen.queryByRole('option', { name: 'Đã rời nhóm' })).toBeNull()
  fireEvent.change(screen.getByRole('combobox'), { target: { value: 'a' } })
  fireEvent.click(screen.getByText('Lưu'))
  await screen.findByText('Đã sửa')
  expect(within(screen.getByRole('list', { name: 'Dòng thời gian phiên âm' })).getByText('Câu đã cập nhật')).toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Nam' })).toBeInTheDocument()
  expect(writes).toHaveBeenCalledExactlyOnceWith('PATCH', '/api/v1/transcripts/m/segments/s2',
    { text: 'Câu đã cập nhật', speakerUserId: 'a', version: 3 })
  await screen.findByText(/Bạn có thể tạo lại tóm tắt/)
})

it('nghe mẫu, kiểm tên khách và cập nhật bộ lọc của cả nhãn', async () => {
  const writes = hostReview(false, false)
  fireEvent.click(await screen.findByText('Gán người nói'))
  fireEvent.click(screen.getByLabelText('Nghe mẫu SPEAKER_1 lúc 00:00:03'))
  await screen.findByLabelText('Audio mẫu SPEAKER_1')
  fireEvent.click(screen.getByLabelText('Gán tên cho SPEAKER_1'))
  fireEvent.change(screen.getByRole('combobox'), { target: { value: 'guest' } })
  fireEvent.change(screen.getByLabelText('Tên khách'), { target: { value: ' A ' } })
  fireEvent.click(screen.getByText('Lưu'))
  await screen.findByText(/Tên khách cần/)
  expect(writes).not.toHaveBeenCalled()
  fireEvent.change(screen.getByLabelText('Tên khách'), { target: { value: ' Khách An ' } })
  fireEvent.click(screen.getByText('Lưu'))
  await screen.findByRole('button', { name: 'Khách An' })
  expect(writes).toHaveBeenCalledExactlyOnceWith('PUT', '/api/v1/transcripts/m/speakers/SPEAKER_1',
    { version: 5, guestName: 'Khách An' })
  expect(screen.queryByText(/Bạn có thể tạo lại tóm tắt/)).toBeNull()
})

it('giữ nội dung đang nhập khi xung đột và cho phép tải lại', async () => {
  const writes = hostReview(true)
  fireEvent.click(await screen.findByLabelText('Sửa đoạn lúc 00:00:03'))
  fireEvent.change(screen.getByLabelText('Nội dung phiên âm'), { target: { value: 'Bản đang sửa' } })
  fireEvent.click(screen.getByText('Lưu'))
  await screen.findByText(/Phiên âm vừa được sửa/)
  expect(screen.getByLabelText('Nội dung phiên âm')).toHaveValue('Bản đang sửa')
  fireEvent.click(screen.getByText('Tải lại phiên âm'))
  await waitFor(() => expect(screen.queryByLabelText('Nội dung phiên âm')).toBeNull())
  expect(writes).toHaveBeenCalledTimes(1)
})
