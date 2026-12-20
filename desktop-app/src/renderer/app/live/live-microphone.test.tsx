import { act, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { LiveMicrophone } from './live-microphone'
import { api } from '@/lib/api/client'
import { realtime } from '@/lib/realtime/connection'
import { startAudioSession, type AudioSession } from '@/audio/session'

vi.mock('@/lib/api/client', () => ({ api: vi.fn() }))
vi.mock('@/lib/realtime/connection', () => ({ realtime: { subscribe: vi.fn(() => () => undefined) } }))
vi.mock('@/audio/session', () => ({
  activeAudioSession: () => active,
  startAudioSession: vi.fn(async () => { active = session; return session }),
  subscribeAudioSession: () => () => undefined,
}))

let active: AudioSession | null = null
const session = {
  meetingId: 'm', pause: vi.fn(), resume: vi.fn(), setMuted: vi.fn(),
  stop: vi.fn(async () => { active = null }),
} as unknown as AudioSession
const live = {
  meetingId: 'm', myStatus: 'JOINED', status: 'LIVE', captureMode: 'PER_DEVICE',
  startedAt: '2026-12-19T02:00:00Z', consentRequired: false,
  invitees: [{ userId: 'u', status: 'JOINED', sendsAudio: true }],
}

afterEach(() => {
  active = null
  vi.clearAllMocks()
})

it.each([{ consentRequired: true }, { status: 'PAUSED' }, { myStatus: 'LEFT' },
  { invitees: [{ userId: 'u', status: 'JOINED', sendsAudio: false }] }])(
  'không mở micro khi chưa được phép %#', async change => {
    vi.mocked(api).mockResolvedValue({ ...live, ...change })
    render(<LiveMicrophone meetingId="m" userId="u" />)
    fireEvent.click(screen.getByText('Bật mic MeetMate'))
    await screen.findByText(/Chưa thể gửi âm thanh/)
    expect(startAudioSession).not.toHaveBeenCalled()
  },
)

it('chỉ mở mic sau thao tác bật, tạm dừng đúng mốc và dừng khi rời phòng', async () => {
  vi.mocked(api).mockResolvedValue(live)
  render(<LiveMicrophone meetingId="m" userId="u" />)
  expect(startAudioSession).not.toHaveBeenCalled()
  fireEvent.click(screen.getByText('Bật mic MeetMate'))
  fireEvent.click(await screen.findByText('Tắt mic MeetMate'))
  expect(session.setMuted).toHaveBeenCalledWith(true)
  const [topic, deliver, options] = vi.mocked(realtime.subscribe).mock.calls[0]!
  expect(topic).toBe('/topic/meetings/m/state')
  act(() => deliver({ meetingId: 'm', kind: 'STATUS_CHANGED', status: 'PAUSED', offsetMs: 1200 }))
  expect(session.pause).toHaveBeenCalledWith(1200)
  act(() => deliver({ meetingId: 'm', kind: 'STATUS_CHANGED', status: 'LIVE' }))
  expect(session.resume).toHaveBeenCalledOnce()
  vi.mocked(api).mockResolvedValue({ ...live, myStatus: 'REMOVED' })
  act(() => options?.onResync?.())
  await waitFor(() => expect(session.stop).toHaveBeenCalledOnce())
})
