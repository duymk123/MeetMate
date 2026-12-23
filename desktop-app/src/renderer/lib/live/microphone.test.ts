import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { startAudioSession, type AudioSession, type SessionUpdate } from '@/audio/session'
import { api } from '@/lib/api/client'
import { realtime } from '@/lib/realtime/connection'
import { createStore } from '@/lib/store'
import { createLiveMic, MIC_IDLE } from './microphone'

// Mic phiên âm của phòng họp trong MeetMate (`keepAlive`). Phần dùng ở SCR-11 của họp ngoài: live-microphone.test.tsx.

let active: AudioSession | null = null
let report = (event: SessionUpdate): void => void event
vi.mock('@/lib/api/client', () => ({ api: vi.fn() }))
vi.mock('@/lib/realtime/connection', () => ({ realtime: { subscribe: vi.fn(() => () => undefined) } }))
vi.mock('@/audio/session', () => ({
  activeAudioSession: () => active,
  startAudioSession: vi.fn(async () => (active = session)),
  subscribeAudioSession: (_: string, listener: typeof report) => {
    report = listener
    return () => undefined
  },
}))
const session = {
  meetingId: 'm', pause: vi.fn(), resume: vi.fn(), setMuted: vi.fn(), stop: vi.fn(async () => { active = null }),
} as unknown as AudioSession
const detail = {
  meetingId: 'm', myStatus: 'JOINED', status: 'LIVE', captureMode: 'PER_DEVICE', startedAt: '2026-12-23T02:00:00Z',
  consentRequired: false, invitees: [{ userId: 'u', status: 'JOINED', sendsAudio: true }],
}

function setup() {
  const state = createStore(MIC_IDLE)
  const mic = createLiveMic({ meetingId: 'm', userId: 'u', state, keepAlive: true })
  const [, deliver, options] = vi.mocked(realtime.subscribe).mock.calls.at(-1)!
  const status = (value: string, offsetMs?: number) => deliver({ meetingId: 'm', kind: 'STATUS_CHANGED', status: value, offsetMs })
  return { mic, state, status, resync: () => options?.onResync?.() }
}
const settle = () => vi.advanceTimersByTimeAsync(0)

beforeEach(() => {
  vi.useFakeTimers()
  vi.mocked(api).mockResolvedValue(detail)
})
afterEach(() => {
  active = null
  vi.clearAllMocks()
  vi.useRealTimers()
})

it('tự ghi khi cuộc họp chạy, không báo gì khi chưa tới lúc; giữ lựa chọn tắt mic', async () => {
  const { mic, state, status } = setup()
  vi.mocked(api).mockResolvedValueOnce({ ...detail, status: 'SCHEDULED', startedAt: null })
  mic.start()
  await settle()
  expect(state.get()).toMatchObject({ sending: false, busy: false, notice: '' })
  mic.setMuted(true)
  status('LIVE')
  await settle()
  expect(startAudioSession).toHaveBeenCalledExactlyOnceWith(expect.objectContaining({ meetingId: 'm', captureMode: 'PER_DEVICE', muted: true }))
  expect(state.get()).toMatchObject({ sending: true, muted: true })
  mic.setMuted(false)
  expect(session.setMuted).toHaveBeenLastCalledWith(false)
  status('PAUSED', 900)
  expect(session.pause).toHaveBeenCalledWith(900)
  expect(state.get()).toMatchObject({ sending: true, paused: true, notice: '' })
  status('LIVE')
  await settle()
  expect(session.resume).toHaveBeenCalledOnce()
  expect(startAudioSession).toHaveBeenCalledOnce()
  status('ENDED')
  expect(session.stop).toHaveBeenCalledOnce()
  expect(state.get().sending).toBe(false)
})

it('mất mạng thì tự thử lại; rút mic thì mở lại bằng mic còn lại; hủy thì thôi', async () => {
  const { mic, state } = setup()
  vi.mocked(api).mockRejectedValueOnce(new Error('offline'))
  mic.start()
  await settle()
  expect(state.get().notice).toMatch(/tự thử lại/)
  await vi.advanceTimersByTimeAsync(5_000)
  expect(state.get()).toMatchObject({ sending: true, notice: '' })

  report({ type: 'mic-ended' })
  expect(state.get()).toMatchObject({ sending: false, notice: 'Đã ngừng ghi giọng của bạn.' })
  await vi.advanceTimersByTimeAsync(5_000)
  expect(state.get().sending).toBe(true)

  report({ type: 'mic-ended' })
  mic.dispose()
  await vi.advanceTimersByTimeAsync(60_000)
  expect(startAudioSession).toHaveBeenCalledTimes(2)
})

it('nối lại realtime: chưa ghi mà cuộc họp đang chạy thì ghi, không còn quyền thì dừng', async () => {
  const { state, resync } = setup()
  resync()
  await settle()
  expect(state.get().sending).toBe(true)
  vi.mocked(api).mockResolvedValue({ ...detail, myStatus: 'REMOVED' })
  resync()
  await settle()
  expect(session.stop).toHaveBeenCalledOnce()
  await vi.advanceTimersByTimeAsync(60_000)
  expect(startAudioSession).toHaveBeenCalledOnce()
})
