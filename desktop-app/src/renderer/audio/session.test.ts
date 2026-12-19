import type { AccessToken } from '@shared/ipc'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { FakeAudioServer } from '@/test/fake-audio-server'
import { CaptureError, type CaptureOptions } from './capture'
import { activeAudioSession, startAudioSession, type AudioSessionDeps, type AudioSessionEvent } from './session'

const STARTED_AT = '2026-12-19T02:00:00.000Z'
const STARTED_MS = Date.parse(STARTED_AT)

let meetingCounter = 0
/** Mỗi test một cuộc họp, vì số thứ tự khung được giữ theo cuộc họp suốt lần mở app. */
const newMeetingId = () => `0d6f2a1c-5b1e-4c2a-9f1e-${String(++meetingCounter).padStart(12, '0')}`

function setup(captureError?: CaptureError) {
  const server = new FakeAudioServer()
  let capture: CaptureOptions | null = null
  const stopCapture = vi.fn(async () => undefined)
  const tokenListeners = new Set<(token: AccessToken) => void>()
  const signOutListeners = new Set<() => void>()
  const deps: AudioSessionDeps = {
    openCapture: vi.fn(async (options: CaptureOptions) => {
      if (captureError) throw captureError
      capture = options
      return { contextSampleRate: 16000, stop: stopCapture }
    }),
    webSocketFactory: server.factory,
    wsBaseUrl: () => 'ws://gateway.test/',
    getToken: async () => 'access-1',
    renewToken: async () => 'access-2',
    onTokenRefreshed: (listener) => {
      tokenListeners.add(listener)
      return () => tokenListeners.delete(listener)
    },
    onSignedOut: (listener) => {
      signOutListeners.add(listener)
      return () => signOutListeners.delete(listener)
    },
    clientSessionId: () => 'client-session-1',
  }
  /** Worklet gửi một khung thu lúc `atMs` tính từ startedAt theo đồng hồ máy. */
  const emitFrame = (atMs: number, sample = 1) => {
    if (!capture) throw new Error('Chưa mở capture')
    capture.onFrame?.({ pcm: Int16Array.from([sample]), capturedAt: STARTED_MS + atMs, level: 0.1 })
  }
  const connect = async () => {
    await vi.advanceTimersByTimeAsync(0)
    server.last.open()
    server.last.ready()
  }
  return {
    server,
    deps,
    emitFrame,
    connect,
    stopCapture,
    captureOptions: () => capture,
    refreshToken: (accessToken: string) => tokenListeners.forEach((listener) => listener({ accessToken, expiresIn: 300 })),
    signOut: () => signOutListeners.forEach((listener) => listener()),
    listeners: () => tokenListeners.size + signOutListeners.size,
  }
}

beforeEach(() => {
  vi.useFakeTimers()
})

afterEach(async () => {
  await activeAudioSession()?.stop()
  vi.useRealTimers()
})

describe('startAudioSession', () => {
  it('PER_DEVICE: mở mic đã chọn, gửi khung có seq tăng dần, capturedAtMs tính từ startedAt', async () => {
    const t = setup()
    const meetingId = newMeetingId()
    await startAudioSession(
      { meetingId, startedAt: STARTED_AT, captureMode: 'PER_DEVICE', deviceId: 'mic-2', clockOffsetMs: 1_500 },
      t.deps,
    )
    expect(t.captureOptions()).toMatchObject({ deviceId: 'mic-2', loopback: undefined })
    expect(t.server.last.url).toBe(`ws://gateway.test/ws/audio?meetingId=${meetingId}`)
    await t.connect()
    t.emitFrame(10_000)
    t.emitFrame(10_200)
    expect(t.server.last.texts[0]).toMatchObject({ type: 'auth', clientSessionId: 'client-session-1', resumeFromSeq: 0 })
    // Đồng hồ máy chậm 1,5 giây so với server.
    expect(t.server.last.frames.map((f) => [f.seq, f.capturedAtMs])).toEqual([
      [0, 11_500],
      [1, 11_700],
    ])
  })

  it('HOST_LOOPBACK xin thêm âm thanh hệ thống cho đúng cuộc họp', async () => {
    const t = setup()
    const meetingId = newMeetingId()
    await startAudioSession({ meetingId, startedAt: STARTED_AT, captureMode: 'HOST_LOOPBACK' }, t.deps)
    expect(t.captureOptions()?.loopback).toEqual({ meetingId })
  })

  it('tắt mic MeetMate thì ngừng gửi, giữ kết nối; bật lại thì gửi tiếp', async () => {
    const t = setup()
    const session = await startAudioSession(
      { meetingId: newMeetingId(), startedAt: STARTED_AT, captureMode: 'PER_DEVICE' },
      t.deps,
    )
    await t.connect()
    t.emitFrame(0)
    session.setMuted(true)
    t.emitFrame(200)
    session.setMuted(false)
    t.emitFrame(400)
    expect(t.server.last.frames.map((f) => f.capturedAtMs)).toEqual([0, 400])
    expect(t.server.last.closedWith).toBeNull()
  })

  it('tạm dừng: bỏ khung thu từ mốc tạm dừng chưa gửi, không gửi tới khi tiếp tục', async () => {
    const t = setup()
    const session = await startAudioSession(
      { meetingId: newMeetingId(), startedAt: STARTED_AT, captureMode: 'PER_DEVICE' },
      t.deps,
    )
    // Chưa nối được: khung nằm trong bộ đệm.
    t.emitFrame(0)
    t.emitFrame(200)
    t.emitFrame(400)
    session.pause(200)
    t.emitFrame(600)
    session.resume()
    t.emitFrame(5_000)
    await t.connect()
    expect(t.server.last.frames.map((f) => f.capturedAtMs)).toEqual([0, 5_000])
  })

  it('vào phòng lúc PAUSED thì chưa gửi; khung thu trước startedAt bị bỏ', async () => {
    const t = setup()
    const session = await startAudioSession(
      { meetingId: newMeetingId(), startedAt: STARTED_AT, captureMode: 'PER_DEVICE', paused: true },
      t.deps,
    )
    await t.connect()
    t.emitFrame(1_000)
    session.resume()
    t.emitFrame(-200)
    t.emitFrame(1_200)
    expect(t.server.last.frames.map((f) => f.capturedAtMs)).toEqual([1_200])
  })

  it('vào lại cùng cuộc họp trong lần mở app thì seq đếm tiếp, resumeFromSeq báo seq kế tiếp', async () => {
    const t = setup()
    const meetingId = newMeetingId()
    const first = await startAudioSession({ meetingId, startedAt: STARTED_AT, captureMode: 'PER_DEVICE' }, t.deps)
    await t.connect()
    t.emitFrame(0)
    t.emitFrame(200)
    await first.stop()

    await startAudioSession({ meetingId, startedAt: STARTED_AT, captureMode: 'PER_DEVICE' }, t.deps)
    await t.connect()
    t.emitFrame(60_000)
    expect(t.server.last.texts[0]).toMatchObject({ type: 'auth', resumeFromSeq: 2 })
    expect(t.server.last.frames.map((f) => f.seq)).toEqual([2])
  })

  it('main có token mới thì gửi frame token', async () => {
    const t = setup()
    await startAudioSession({ meetingId: newMeetingId(), startedAt: STARTED_AT, captureMode: 'PER_DEVICE' }, t.deps)
    await t.connect()
    t.refreshToken('access-3')
    expect(t.server.last.texts.at(-1)).toEqual({ type: 'token', accessToken: 'access-3' })
  })

  it('đăng xuất thì đóng /ws/audio, tắt mic, bỏ đăng ký', async () => {
    const t = setup()
    const session = await startAudioSession(
      { meetingId: newMeetingId(), startedAt: STARTED_AT, captureMode: 'PER_DEVICE' },
      t.deps,
    )
    await t.connect()
    t.signOut()
    await vi.advanceTimersByTimeAsync(0)
    expect(t.server.last.closedWith).toBe(1000)
    expect(t.stopCapture).toHaveBeenCalledTimes(1)
    expect(session.status.get()).toBe('stopped')
    expect(t.listeners()).toBe(0)
    expect(activeAudioSession()).toBeNull()
  })

  it('cuộc họp kết thúc (4410): báo màn hình và tắt mic', async () => {
    const t = setup()
    const events: AudioSessionEvent[] = []
    await startAudioSession(
      {
        meetingId: newMeetingId(),
        startedAt: STARTED_AT,
        captureMode: 'PER_DEVICE',
        onEvent: (event) => events.push(event),
      },
      t.deps,
    )
    await t.connect()
    t.server.last.serverClose(4410, 'MEETING_ENDED')
    await vi.advanceTimersByTimeAsync(0)
    expect(events).toEqual([{ type: 'stopped', reason: 'MEETING_ENDED' }])
    expect(t.stopCapture).toHaveBeenCalledTimes(1)
  })

  it('mỗi lúc một phiên: mở phiên mới thì dừng phiên cũ', async () => {
    const t = setup()
    const first = await startAudioSession(
      { meetingId: newMeetingId(), startedAt: STARTED_AT, captureMode: 'PER_DEVICE' },
      t.deps,
    )
    const second = await startAudioSession(
      { meetingId: newMeetingId(), startedAt: STARTED_AT, captureMode: 'PER_DEVICE' },
      t.deps,
    )
    expect(first.status.get()).toBe('stopped')
    expect(activeAudioSession()).toBe(second)
  })

  it('không mở được mic thì ném CaptureError, không mở /ws/audio', async () => {
    const t = setup(new CaptureError('MIC_PERMISSION_DENIED'))
    await expect(
      startAudioSession({ meetingId: newMeetingId(), startedAt: STARTED_AT, captureMode: 'PER_DEVICE' }, t.deps),
    ).rejects.toMatchObject({ code: 'MIC_PERMISSION_DENIED' })
    await vi.advanceTimersByTimeAsync(0)
    expect(t.server.sockets).toHaveLength(0)
    expect(activeAudioSession()).toBeNull()
    expect(t.listeners()).toBe(0)
  })
})
