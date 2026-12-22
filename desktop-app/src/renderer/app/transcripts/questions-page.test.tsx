import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter, Route, Routes, useLocation } from 'react-router'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { Providers } from '@/app/providers'
import { clearAccessToken, setAccessToken } from '@/lib/auth/access-token'
import { QuestionsPage } from './questions-page'

const question = 'Nhóm chốt ngày demo nào?'
const answer = { answer: 'Thứ Sáu, ngày 18/12.', found: true, aiGenerated: true, remainingToday: 19,
  sources: [{ segmentId: 's10', startMs: 72000, speakerName: 'Lan' }] }
const post = vi.fn<(init: RequestInit) => Promise<Response>>(async () => Response.json(answer))
let status = 'ENDED'

function Destination() {
  const location = useLocation()
  return <p>{location.pathname + location.search}</p>
}

function show() {
  return render(<MemoryRouter initialEntries={['/meetings/m/questions']}><Providers><Routes>
    <Route path="/meetings/:meetingId/questions" element={<QuestionsPage />} />
    <Route path="/meetings/:meetingId" element={<Destination />} />
  </Routes></Providers></MemoryRouter>)
}

beforeEach(() => {
  status = 'ENDED'
  vi.stubEnv('VITE_API_BASE_URL', 'http://gateway.test')
  vi.stubGlobal('fetch', vi.fn(async (url: URL, init: RequestInit) => {
    if (url.pathname === '/api/v1/meetings/m') return Response.json({ title: 'Họp tuần', status })
    if (url.pathname === '/api/v1/transcripts/m/questions' && !url.search && init.method === 'POST') return post(init)
    throw new Error('Ngoài hợp đồng')
  }))
  setAccessToken({ accessToken: 'test', expiresIn: 3600 })
})
afterEach(() => {
  clearAccessToken()
  vi.unstubAllEnvs()
  vi.unstubAllGlobals()
  post.mockClear()
})

async function send(value = question) {
  const input = await screen.findByLabelText('Câu hỏi của bạn')
  fireEvent.change(input, { target: { value } })
  fireEvent.click(screen.getByText('Gửi câu hỏi'))
}

it('gửi câu đã cắt khoảng trắng, hiển thị số lượt, mở đúng đoạn nguồn và xóa nội dung khi rời trang', async () => {
  show()
  await send('  ' + question + '  ')
  await screen.findByText(answer.answer)
  expect(JSON.parse(String(post.mock.calls[0]![0].body))).toEqual({ question })
  expect(screen.getByText('Do AI tạo')).toBeInTheDocument()
  expect(screen.getByText(/19\/20 lượt/)).toBeInTheDocument()
  fireEvent.click(screen.getByText('Lan'))
  await screen.findByText('/meetings/m?segmentId=s10')
  expect(screen.queryByText(answer.answer)).not.toBeInTheDocument()
  expect(JSON.stringify(localStorage)).not.toContain(question)
  expect(JSON.stringify(localStorage)).not.toContain(answer.answer)
})

it('không hỏi khi cuộc họp đang diễn ra', async () => {
  status = 'LIVE'
  show()
  await screen.findByText(/khi cuộc họp kết thúc/)
  expect(screen.queryByRole('textbox')).not.toBeInTheDocument()
})

it.each(['abcd', ' ', 'a'.repeat(501)])('kiểm tra độ dài trước khi gọi API (%#)', async value => {
  show()
  await send(value)
  expect(await screen.findByRole('alert')).toHaveTextContent('5 đến 500')
  expect(post).not.toHaveBeenCalled()
})

it('không hiển thị nguồn khi không có kết quả', async () => {
  post.mockResolvedValueOnce(Response.json({ ...answer, found: false, sources: [],
    answer: 'Không tìm thấy nội dung này trong cuộc họp' }))
  show()
  await send()
  await screen.findByText('Không tìm thấy nội dung này trong cuộc họp')
  expect(screen.queryByText('Nguồn trong bản phiên âm')).not.toBeInTheDocument()
})

it.each([
  [429, 'RATE_LIMITED', '2 phút'],
  [503, 'LLM_UNAVAILABLE', 'không tính vào hạn mức'],
  [409, 'LLM_MODE_UNAVAILABLE', 'không còn khả dụng'],
  [410, 'TRANSCRIPT_EXPIRED', 'hết hạn lưu'],
  [404, 'NOT_FOUND', 'không có quyền'],
] as const)('hiện thông báo %i %s', async (statusCode, code, message) => {
  post.mockResolvedValueOnce(Response.json({ code, retryAfterSeconds: 120 }, { status: statusCode }))
  show()
  await send()
  expect(await screen.findByRole('alert')).toHaveTextContent(message)
  expect(post).toHaveBeenCalledTimes(1)
})

it('khóa nút khi gửi và hủy yêu cầu khi thoát', async () => {
  post.mockImplementationOnce(init => new Promise((_, reject) => {
    init.signal?.addEventListener('abort', () => reject(new Error('Đã hủy')))
  }))
  const view = show()
  await send()
  await waitFor(() => expect(post).toHaveBeenCalledTimes(1))
  expect(screen.getByRole('button')).toBeDisabled()
  const signal = post.mock.calls[0]![0].signal
  view.unmount()
  expect(signal?.aborted).toBe(true)
})
