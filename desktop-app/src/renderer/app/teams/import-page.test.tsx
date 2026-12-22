import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { Providers } from '@/app/providers'
import { clearAccessToken, setAccessToken } from '@/lib/auth/access-token'
import { session } from '@/lib/auth/session'
import { ImportPage } from './import-page'

const key = 'meetmate.upload.me.team'
const upload = { uploadId: 'r', status: 'UPLOADING', partSizeBytes: 4, totalParts: 2,
  expiresAt: new Date(Date.now() + 86400000).toISOString(), receivedParts: [] }
const file = { name: 'thu.wav', sizeBytes: 6, fileId: 'id' }
const readPart = vi.fn(async ({ length }: { length: number }) => ({ ok: true, value: new ArrayBuffer(length) }))
const imports = vi.fn()
let fail = false
const fetcher = vi.fn(async (url: URL, init: RequestInit) => {
  const path = url.pathname
  if (path.endsWith('/members')) return Response.json([{ userId: 'guest', displayName: 'Lan' }])
  if (path.endsWith('/uploads')) return Response.json(upload, { status: 201 })
  if (path.endsWith('/uploads/r')) return Response.json({ ...upload, receivedParts: [1] })
  if (path.includes('/parts/')) {
    if (fail && path.endsWith('/2')) throw new Error('Mất mạng')
    return new Response(null, { status: 204 })
  }
  if (path.endsWith('/complete')) return Response.json({ status: 'READY', recordingId: 'r', durationSeconds: 90 })
  if (path.endsWith('/meetings/imports')) {
    imports(JSON.parse(String(init.body)), new Headers(init.headers).get('Idempotency-Key'))
    return Response.json({ meetingId: 'm' }, { status: 201 })
  }
  throw new Error('Đường dẫn ngoài hợp đồng')
})

beforeEach(() => {
  fail = false
  vi.stubEnv('VITE_API_BASE_URL', 'http://gateway.test')
  vi.stubGlobal('fetch', fetcher)
  vi.stubGlobal('meetmate', { file: { pickRecording: async () => ({ ok: true, value: file }), readPart } })
  setAccessToken({ accessToken: 'test', expiresIn: 3600 })
  session.setAuthenticated({ userId: 'me', displayName: 'Nam', email: 'me@example.test', roles: [], avatarUrl: null })
})
afterEach(() => {
  session.setAnonymous()
  clearAccessToken()
  localStorage.removeItem(key)
  vi.unstubAllEnvs()
  vi.unstubAllGlobals()
  vi.clearAllMocks()
})

async function form() {
  const view = render(<MemoryRouter initialEntries={['/teams/team/import']}><Providers><Routes>
    <Route path="/teams/:teamId/import" element={<ImportPage />} />
    <Route path="/meetings/m" element={<p>Đã mở cuộc họp</p>} />
  </Routes></Providers></MemoryRouter>)
  fireEvent.click(screen.getByText('Chọn file ghi âm'))
  await screen.findByText(/thu.wav \(/)
  fireEvent.change(screen.getByLabelText('Tiêu đề cuộc họp'), { target: { value: 'Họp tuần' } })
  fireEvent.change(screen.getByLabelText('Thời gian bắt đầu'), { target: { value: '2025-01-01T10:00' } })
  fireEvent.change(screen.getByLabelText(/Chương trình/), { target: { value: 'Một\n Hai ' } })
  fireEvent.click(await screen.findByLabelText('Lan'))
  return view
}

it('chỉ tải khi có đồng ý, gửi nhị phân rồi tạo cuộc họp với cùng recordingId', async () => {
  await form()
  fireEvent.click(screen.getByText('Tải lên'))
  await screen.findByText(/Cần xác nhận/)
  expect(readPart).not.toHaveBeenCalled()
  fireEvent.click(screen.getByLabelText(/Tôi đã được/))
  fireEvent.click(screen.getByText('Tải lên'))
  await screen.findByText('Đã mở cuộc họp')
  const parts = fetcher.mock.calls.filter(([, opts]) => opts.method === 'PUT')
  expect(parts.map(([, opts]) => (opts.body as Blob).size)).toEqual([4, 2])
  expect(imports).toHaveBeenCalledWith(expect.objectContaining({
    participantIds: ['guest'], agenda: ['Một', 'Hai'], consentConfirmed: true, recordingId: 'r', teamId: 'team',
  }), 'r')
  expect(localStorage.getItem(key)).toBeNull()
})

it('mở lại sau gián đoạn, chỉ đọc và gửi phần còn thiếu', async () => {
  fail = true
  const view = await form()
  fireEvent.click(screen.getByLabelText(/Tôi đã được/))
  fireEvent.click(screen.getByText('Tải lên'))
  await screen.findByText('Tiếp tục tải lên')
  expect(imports).not.toHaveBeenCalled()
  expect(JSON.parse(localStorage.getItem(key)!)).toEqual({
    name: file.name, sizeBytes: 6, uploadId: 'r', expiresAt: upload.expiresAt,
  })
  view.unmount()
  fail = false
  readPart.mockClear()
  await form()
  fireEvent.click(screen.getByLabelText(/Tôi đã được/))
  fireEvent.click(screen.getByText('Tiếp tục tải lên'))
  await waitFor(() => expect(imports).toHaveBeenCalledTimes(1))
  expect(readPart).toHaveBeenCalledExactlyOnceWith({ fileId: 'id', offset: 4, length: 2 })
})

it('xóa thông tin phiên hết hạn khi mở lại ứng dụng', async () => {
  localStorage.setItem(key, JSON.stringify({
    name: file.name, sizeBytes: 6, uploadId: 'r', expiresAt: new Date(0).toISOString(),
  }))
  await form()
  expect(localStorage.getItem(key)).toBeNull()
  expect(screen.getByText('Tải lên')).toBeEnabled()
})
