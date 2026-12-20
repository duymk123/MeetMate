import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { Providers } from '@/app/providers'
import { clearAccessToken, setAccessToken } from '@/lib/auth/access-token'
import { ReviewPage } from './review-page'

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

beforeEach(() => {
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
    <Routes><Route path="/meetings/:meetingId" element={<ReviewPage />} /></Routes>
  </MemoryRouter></Providers>)
}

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

it('cuộc họp đang diễn ra chỉ mở liên kết trực tiếp', async () => {
  status = 'LIVE'
  open()
  expect(await screen.findByRole('link')).toHaveAttribute('href', '/meetings/m/live')
  expect(get).toHaveBeenCalledTimes(1)
})
