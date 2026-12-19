import { act, render, screen, waitFor } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { LiveTranscript } from './live-transcript-page'
import { bindTranscriptAudio } from '@/lib/live/transcript'

const hub = vi.hoisted(() => ({ deliver: undefined as ((message: { body: string }) => void) | undefined,
  lastTopic: '', authorization: '' }))
vi.mock('@stomp/stompjs', () => ({
  Client: class {
    beforeConnect!: () => Promise<void>
    onConnect!: () => void
    connectHeaders!: { Authorization: string }
    async activate() { await this.beforeConnect(); hub.authorization = this.connectHeaders.Authorization; this.onConnect() }
    deactivate() { return Promise.resolve() }
    watchForReceipt() {}
    subscribe(topic: string, fn: typeof hub.deliver) { hub.lastTopic = topic; hub.deliver = fn }
  },
}))

afterEach(() => { vi.unstubAllGlobals(); vi.unstubAllEnvs() })

it('ghép lịch sử phân trang với STOMP, cập nhật đúng dòng khi nhận lại và chỉ hiện bản tạm của phòng này', async () => {
  vi.stubEnv('VITE_API_BASE_URL', 'http://gateway.test')
  vi.stubEnv('VITE_WS_BASE_URL', 'ws://gateway.test')
  vi.stubGlobal('meetmate', { auth: { accessToken: async () => ({ accessToken: 'test', expiresIn: 3600 }) } })
  const historyLine = { segmentId: 'one', startMs: 0, endMs: 1000, speaker: { speakerKey: 'user:a', displayName: 'Nam' },
    text: 'Câu đầu', confidence: 0.9 }
  const fetchMock = vi.fn(async (url: URL) => Response.json(url.searchParams.get('fromMs') === '0'
    ? { segments: [historyLine], hasMore: true, nextFromMs: 1200 } : { segments: [], hasMore: false }))
  vi.stubGlobal('fetch', fetchMock)
  const { unmount } = render(<LiveTranscript meetingId="meeting" />)
  await screen.findByText('Câu đầu')
  expect(hub.lastTopic).toBe('/topic/meetings/meeting/transcript')
  expect(hub.authorization).toBe('Bearer test')
  await waitFor(() => expect(fetchMock.mock.calls.some(([url]) => url.searchParams.get('fromMs') === '1200')).toBe(true))
  const socket = new EventTarget() as WebSocket
  const unbind = bindTranscriptAudio('meeting', socket)
  const message = { type: 'partial', text: 'Đang nói', startMs: 1400 }
  act(() => socket.dispatchEvent(new MessageEvent('message', { data: JSON.stringify(message) })))
  expect(screen.getByLabelText('Phiên âm tạm của bạn')).toHaveTextContent('Đang nói')
  act(() => socket.dispatchEvent(new MessageEvent('message', { data: '{"type":"status","transcriptionLagging":true}' })))
  expect(screen.getByText('Phiên âm đang chậm')).toBeInTheDocument()
  const event = { meetingId: 'meeting', segmentId: 'two', startMs: 1400, endMs: 2000,
    speakerName: 'Người nói 2', speakerKey: 'label:SPEAKER_2', text: 'Đã chốt', confidence: 0.9 }
  act(() => {
    for (let i = 0; i < 2; i++) hub.deliver?.({ body: JSON.stringify(event) })
    hub.deliver?.({ body: JSON.stringify({ ...event, meetingId: 'other', text: 'Phòng khác' }) })
  })
  expect(screen.getAllByText('Đã chốt')).toHaveLength(1)
  expect(screen.getByText('Người nói 2')).toBeInTheDocument()
  expect(screen.queryByText('Đang nói')).not.toBeInTheDocument()
  expect(screen.queryByText('Phòng khác')).not.toBeInTheDocument()
  unbind()
  unmount()
})
