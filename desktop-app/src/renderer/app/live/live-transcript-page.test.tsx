import { act, render, screen, waitFor } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { LiveTranscript } from './live-transcript-page'
import { activeAudioSession, startAudioSession } from '@/audio/session'
import { clearAccessToken } from '@/lib/auth/access-token'
import { FakeAudioServer } from '@/test/fake-audio-server'
import type { SubscribeOptions } from '@/lib/realtime/realtime'

const hub = vi.hoisted(() => ({
  deliver: undefined as ((message: unknown) => void) | undefined,
  options: {} as SubscribeOptions,
  lastTopic: '',
}))
vi.mock('@/lib/realtime/connection', () => ({
  realtime: {
    status: { subscribe: () => () => undefined },
    subscribe(topic: string, fn: typeof hub.deliver, options: SubscribeOptions) {
      hub.lastTopic = topic
      hub.deliver = fn
      hub.options = options
      return () => { hub.deliver = undefined }
    },
  },
}))

afterEach(async () => {
  await activeAudioSession()?.stop()
  clearAccessToken()
  vi.unstubAllGlobals()
  vi.unstubAllEnvs()
})

async function audio(meetingId: string) {
  const server = new FakeAudioServer()
  await startAudioSession({ meetingId, startedAt: new Date().toISOString(), captureMode: 'PER_DEVICE' }, {
    openCapture: async () => ({ contextSampleRate: 16000, stop: async () => undefined }),
    webSocketFactory: server.factory,
    wsBaseUrl: () => 'ws://gateway.test',
    getToken: async () => 'test',
    renewToken: async () => 'test',
    onTokenRefreshed: () => () => undefined,
    onSignedOut: () => () => undefined,
    clientSessionId: () => crypto.randomUUID(),
  })
  await waitFor(() => expect(server.sockets).toHaveLength(1))
  server.last.open()
  server.last.ready()
  return server.last
}

it('ghép lịch sử phân trang với STOMP, cập nhật đúng dòng khi nhận lại và chỉ hiện bản tạm của phòng này', async () => {
  vi.stubEnv('VITE_API_BASE_URL', 'http://gateway.test')
  vi.stubEnv('VITE_WS_BASE_URL', 'ws://gateway.test')
  vi.stubGlobal('meetmate', { auth: { accessToken: async () => ({ ok: true, value: { accessToken: 'test', expiresIn: 3600 } }) } })
  const historyLine = { segmentId: 'one', startMs: 0, endMs: 1000, speaker: { speakerKey: 'user:a', displayName: 'Nam' },
    text: 'Câu đầu', confidence: 0.9 }
  const fetchMock = vi.fn(async (url: URL, init: RequestInit) => {
    expect(new Headers(init.headers).get('Authorization')).toBe('Bearer test')
    return Response.json(url.searchParams.get('fromMs') === '0'
    ? { segments: [historyLine], hasMore: true, nextFromMs: 1200 } : { segments: [], hasMore: false })
  })
  vi.stubGlobal('fetch', fetchMock)
  const { unmount } = render(<LiveTranscript meetingId="meeting" />)
  await screen.findByText('Câu đầu')
  expect(hub.lastTopic).toBe('/topic/meetings/meeting/transcript')
  act(() => hub.options.onResync?.())
  await waitFor(() => expect(fetchMock.mock.calls.some(([url]) => url.searchParams.get('fromMs') === '1200')).toBe(true))
  const other = await audio('other')
  act(() => other.reply({ type: 'partial', text: 'Phòng khác', startMs: 100 }))
  expect(screen.queryByText('Phòng khác')).not.toBeInTheDocument()
  const socket = await audio('meeting')
  const message = { type: 'partial', text: 'Đang nói', startMs: 1400 }
  act(() => socket.reply(message))
  expect(screen.getByLabelText('Phiên âm tạm của bạn')).toHaveTextContent('Đang nói')
  act(() => socket.reply({ type: 'status', transcriptionLagging: true }))
  expect(screen.getByText('Phiên âm đang chậm')).toBeInTheDocument()
  const event = { meetingId: 'meeting', segmentId: 'two', startMs: 1400, endMs: 2000,
    speakerName: 'Người nói 2', speakerKey: 'label:SPEAKER_2', text: 'Đã chốt', confidence: 0.9 }
  act(() => {
    for (let i = 0; i < 2; i++) hub.deliver?.(event)
    hub.deliver?.({ ...event, meetingId: 'other', text: 'Phòng khác' })
  })
  expect(screen.getAllByText('Đã chốt')).toHaveLength(1)
  expect(screen.getByText('Người nói 2')).toBeInTheDocument()
  expect(screen.queryByText('Đang nói')).not.toBeInTheDocument()
  expect(screen.queryByText('Phòng khác')).not.toBeInTheDocument()
  act(() => socket.reply(message))
  await act(async () => { await activeAudioSession()?.stop() })
  expect(screen.queryByText('Đang nói')).not.toBeInTheDocument()
  expect(screen.queryByText('Phiên âm đang chậm')).not.toBeInTheDocument()
  act(() => hub.options.onError?.('FORBIDDEN'))
  expect(screen.queryByText('Đã chốt')).not.toBeInTheDocument()
  expect(screen.getByText('Bạn không có quyền xem phiên âm.')).toBeInTheDocument()
  expect(hub.deliver).toBeUndefined()
  unmount()
})
