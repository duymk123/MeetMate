import type { ForegroundSample, IdleSample, MeetmateFocusApi } from '@shared/ipc'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { ApiError } from '@/lib/api/errors'
import type { FocusSessionBundle, MonitoredMeeting, RaiseWarningBody, SignalType, WarningDto } from '@/lib/api/focus'
import { createFocusMonitor, type FocusMonitorDeps } from '@/lib/focus/monitor'
import { activeNudges } from '@/lib/focus/nudges'
import { createWarningOutbox } from '@/lib/focus/outbox'
import type { SubscribeOptions } from '@/lib/realtime/realtime'
import { createStore } from '@/lib/store'

const T0 = Date.parse('2026-12-20T03:00:00Z')
const iso = (seconds: number): string => new Date(T0 + seconds * 1000).toISOString()
const S1 = 'S1_OFF_MEETING_APP'
const S4 = 'S4_IDLE_SILENT'
const SHORT = { nudgeAfterSeconds: 60, warnAfterSeconds: 120 }

const MEETING: MonitoredMeeting = {
  meetingId: 'm-1',
  status: 'LIVE',
  startedAt: iso(-600),
  myRole: 'PARTICIPANT',
  myStatus: 'JOINED',
  consentRequired: false,
  focusPolicy: { enabled: true, level: 'MEDIUM', cameraEnabled: false },
}

type App = Omit<ForegroundSample, 'at'>
const ZOOM: App = { kind: 'MEETING', category: 'MEETING', itemKey: 'zoom', matchedBy: 'PROCESS' }
const YOUTUBE: App = { kind: 'RESTRICTED', category: 'VIDEO', itemKey: 'youtube', matchedBy: 'TITLE' }
const UNKNOWN: App = { kind: 'UNKNOWN', category: null, itemKey: null, matchedBy: null }

const offline = new ApiError({ code: 'NETWORK_ERROR', status: 0 })
const error = (code: string, status: number) => new ApiError({ code, status })

/** Main giả: phát mẫu mỗi 2 giây giữa `start` và `stop`, như src/main/monitor/focus-monitor.ts. */
function fakeMain() {
  const main = {
    app: ZOOM,
    idleSeconds: 0,
    catalogVersion: 4,
    reading: false,
    start: vi.fn<MeetmateFocusApi['start']>(async ({ catalogVersion }) => {
      if (catalogVersion !== main.catalogVersion) return { ok: true, value: { started: false } }
      main.reading = true
      sample()
      return { ok: true, value: { started: true } }
    }),
    stop: vi.fn(async () => {
      main.reading = false
    }),
    updateCatalog: vi.fn<MeetmateFocusApi['updateCatalog']>(async (catalog) => {
      main.catalogVersion = catalog.catalogVersion
    }),
    onForeground: (listener: (sample: ForegroundSample) => void) => {
      foreground.add(listener)
      return () => void foreground.delete(listener)
    },
    onIdle: (listener: (sample: IdleSample) => void) => {
      idle.add(listener)
      return () => void idle.delete(listener)
    },
  }
  const foreground = new Set<(sample: ForegroundSample) => void>()
  const idle = new Set<(sample: IdleSample) => void>()
  function sample() {
    const at = Date.now()
    foreground.forEach((listener) => listener({ at, ...main.app }))
    idle.forEach((listener) => listener({ at, idleSeconds: main.idleSeconds, locked: false }))
  }
  setInterval(() => main.reading && sample(), 2_000)
  return main
}

function setup(options: { signals?: SignalType[]; withoutMain?: boolean } = {}) {
  const meeting = { ...MEETING }
  const bundle: FocusSessionBundle = {
    session: { sessionId: 's-1', meetingId: 'm-1', userId: 'u-1', status: 'ACTIVE', openedAt: iso(0) },
    policy: {
      meetingId: 'm-1',
      level: 'MEDIUM',
      cameraEnabled: false,
      enabledSignals: options.signals ?? [S1, S4],
      thresholds: { [S1]: SHORT, [S4]: { nudgeAfterSeconds: 300, warnAfterSeconds: 300 } },
      appExceptions: ['zalo'],
    },
    catalogVersion: 4,
  }
  const calls: string[] = []
  const api = {
    meeting: vi.fn(async () => ({ ...meeting })),
    openSession: vi.fn<FocusMonitorDeps['api']['openSession']>(async () => structuredClone(bundle)),
    updateSignals: vi.fn(async () => undefined),
    changeSession: vi.fn<FocusMonitorDeps['api']['changeSession']>(async (_, action) => {
      calls.push(action)
    }),
    appCatalog: vi.fn(async () => ({ catalogVersion: 5, items: [] })),
  }
  const raise = vi.fn(async (_: string, body: RaiseWarningBody) => {
    calls.push('raise')
    return { warningId: `w-${body.startedAt}`, meetingId: 'm-1' } as WarningDto
  })
  const end = vi.fn(async (warningId: string, endedAt: string) => {
    calls.push(`end ${endedAt}`)
    return { warningId, meetingId: 'm-1' } as WarningDto
  })
  const outbox = createWarningOutbox({ raise, end, onSaved: () => undefined })
  outbox.open('u-1')
  const hub = { topic: '', deliver: (payload: unknown): void => void payload, options: {} as SubscribeOptions, subscribed: 0 }
  const main = fakeMain()
  const audio: { current: { meetingId: string; level: ReturnType<typeof createStore<number>> } | null } = { current: null }
  const monitor = createFocusMonitor({
    api,
    outbox,
    realtime: {
      subscribe(topic, deliver, subscribeOptions = {}) {
        Object.assign(hub, { topic, deliver, options: subscribeOptions })
        hub.subscribed += 1
        return () => void (hub.subscribed -= 1)
      },
    },
    bridge: () => (options.withoutMain ? undefined : main),
    audioSession: () => audio.current,
    userId: () => 'u-1',
  })
  return {
    monitor, meeting, bundle, api, raise, end, calls, hub, main, audio, outbox,
    state: () => monitor.state.get(),
    status: (status: string, offsetMs?: number) => {
      meeting.status = status as MonitoredMeeting['status']
      hub.deliver({ meetingId: 'm-1', kind: 'STATUS_CHANGED', status, offsetMs, occurredAt: iso(0) })
    },
  }
}

const seconds = (value: number) => vi.advanceTimersByTimeAsync(value * 1000)

beforeEach(() => {
  vi.useFakeTimers({ now: T0 })
})

afterEach(() => {
  vi.useRealTimers()
  activeNudges.set([])
  localStorage.clear()
})

describe('mở phiên', () => {
  it('đủ điều kiện thì mở phiên, đọc tín hiệu và hiện tín hiệu đang bật', async () => {
    const { monitor, api, main, hub, state } = setup()
    monitor.enter(MEETING)
    expect(state().status).toBe('opening')
    await seconds(0)
    expect(api.openSession).toHaveBeenCalledWith(
      { meetingId: 'm-1', clientStartedAt: iso(0), unavailableSignals: [] },
      expect.any(Function),
    )
    expect(api.meeting).not.toHaveBeenCalled()
    expect(main.start).toHaveBeenCalledWith({ sessionId: 's-1', catalogVersion: 4, appExceptions: ['zalo'] })
    expect(api.appCatalog).not.toHaveBeenCalled()
    expect(hub.topic).toBe('/topic/meetings/m-1/state')
    expect(state()).toEqual({ status: 'active', meetingId: 'm-1', signals: [S1, S4], unavailable: [], error: null })
    // SCR-11 tải lại cuộc họp không mở thêm phiên.
    monitor.enter(MEETING)
    await seconds(5)
    expect(api.openSession).toHaveBeenCalledTimes(1)
  })

  it.each<[string, Partial<MonitoredMeeting>]>([
    ['chưa vào phòng', { myStatus: 'INVITED' }],
    ['đã rời phòng', { myStatus: 'LEFT' }],
    ['chưa đồng ý điều khoản', { consentRequired: true }],
    ['cuộc họp tắt giám sát', { focusPolicy: { enabled: false, level: 'LIGHT', cameraEnabled: false } }],
    ['cuộc họp đã kết thúc', { status: 'ENDED' }],
  ])('%s thì không giám sát', async (_, change) => {
    const { monitor, api, main, state } = setup()
    monitor.enter({ ...MEETING, ...change })
    await seconds(5)
    expect(state().status).toBe('off')
    expect(api.openSession).not.toHaveBeenCalled()
    expect(main.start).not.toHaveBeenCalled()
  })

  it('cuộc họp chưa bắt đầu thì chờ, LIVE thì mở phiên', async () => {
    const { monitor, api, status, state } = setup()
    monitor.enter({ ...MEETING, status: 'SCHEDULED' })
    await seconds(60)
    expect(state().status).toBe('waiting')
    expect(api.openSession).not.toHaveBeenCalled()
    status('LIVE', 0)
    await seconds(0)
    expect(state().status).toBe('active')
  })

  it('INVALID_STATE ngay sau khi bắt đầu thì thử lại, chưa báo lỗi; kéo dài thì báo và có "Thử lại"', async () => {
    const { monitor, api, state } = setup()
    api.openSession.mockRejectedValue(error('INVALID_STATE', 409))
    monitor.enter(MEETING)
    await seconds(4)
    expect(api.openSession).toHaveBeenCalledTimes(2)
    expect(state()).toMatchObject({ status: 'opening', error: null })
    await seconds(60)
    expect(state().status).toBe('error')
    expect(state().error).toBeTruthy()
    api.openSession.mockResolvedValue(setup().bundle)
    monitor.retry()
    await seconds(0)
    expect(state()).toMatchObject({ status: 'active', error: null })
  })

  it.each([
    ['FOCUS_NOT_ENABLED', 409], ['CONSENT_REQUIRED', 409], ['NOT_FOUND', 404],
  ])('%s thì không giám sát, không thử lại', async (code, status) => {
    const { monitor, api, hub, state } = setup()
    api.openSession.mockRejectedValue(error(code, status))
    monitor.enter(MEETING)
    await seconds(120)
    expect(api.openSession).toHaveBeenCalledTimes(1)
    expect(state().status).toBe('off')
    expect(hub.subscribed).toBe(0)
  })

  it('khác phiên bản danh mục thì tải về, đưa cho main rồi mới đọc', async () => {
    const { monitor, bundle, main, api } = setup()
    bundle.catalogVersion = 5
    monitor.enter(MEETING)
    await seconds(0)
    expect(main.updateCatalog).toHaveBeenCalledWith({ catalogVersion: 5, items: [] })
    expect(main.start.mock.calls.map(([params]) => params.catalogVersion)).toEqual([5, 5])
    expect(main.reading).toBe(true)
    expect(api.updateSignals).not.toHaveBeenCalled()
  })

  it('không tải được danh mục thì báo S1, S4 chưa chạy, có mạng thì chạy lại', async () => {
    const { monitor, bundle, main, api, state } = setup()
    bundle.catalogVersion = 5
    api.appCatalog.mockRejectedValueOnce(offline)
    monitor.enter(MEETING)
    await seconds(12)
    expect(state().unavailable).toEqual([S1, S4])
    await seconds(8)
    expect(main.reading).toBe(true)
    expect(state().unavailable).toEqual([])
  })
})

describe('cảnh báo', () => {
  it('mở YouTube quá ngưỡng thì nhắc, gửi cảnh báo không có tên cửa sổ, quay lại thì gửi mốc kết thúc', async () => {
    const { monitor, main, raise, end } = setup()
    monitor.enter(MEETING)
    main.app = YOUTUBE
    await seconds(62)
    expect(activeNudges.get()).toEqual([S1])
    expect(raise).not.toHaveBeenCalled()
    await seconds(120)
    expect(raise).toHaveBeenCalledTimes(1)
    const [sessionId, body] = raise.mock.calls[0]!
    expect(sessionId).toBe('s-1')
    expect(body).toEqual({
      clientEventId: expect.any(String),
      signal: S1,
      appCategory: 'VIDEO',
      catalogItemKey: 'youtube',
      startedAt: expect.any(String),
      confidence: 0.85,
    })
    expect(Date.parse(body.startedAt) - T0).toBeLessThanOrEqual(2_000)
    main.app = ZOOM
    await seconds(10)
    expect(end).toHaveBeenCalledTimes(1)
    expect(activeNudges.get()).toEqual([])
  })

  it('mốc gửi lên theo giờ server, độ lệch chỉ lấy ở lần mở phiên đầu', async () => {
    const { monitor, main, api, hub, bundle, raise } = setup()
    const ahead = [30, 90]
    api.openSession.mockImplementation(async (_, onResponse) => {
      const at = Date.now()
      const date = new Date(at + (ahead.shift() ?? 0) * 1000).toUTCString()
      onResponse({ headers: new Headers({ Date: date }), sentAt: at, receivedAt: at })
      return structuredClone(bundle)
    })
    monitor.enter(MEETING)
    main.app = YOUTUBE
    await seconds(10)
    hub.options.onResync?.()
    await seconds(175)
    expect(api.openSession).toHaveBeenCalledTimes(2)
    expect(raise).toHaveBeenCalledTimes(1)
    const startedAt = (Date.parse(raise.mock.calls[0]![1].startedAt) - T0) / 1000
    expect(startedAt).toBeGreaterThanOrEqual(30)
    expect(startedAt).toBeLessThan(33)
  })

  it('không thao tác, không nói: S4 không kèm ứng dụng, độ tin cậy theo mic; "Tôi đang nghe" đếm lại', async () => {
    const { monitor, main, raise } = setup()
    monitor.enter(MEETING)
    main.idleSeconds = 10_000
    await seconds(400)
    expect(activeNudges.get()).toEqual([S4])
    monitor.confirmListening()
    expect(activeNudges.get()).toEqual([])
    await seconds(400)
    expect(raise).not.toHaveBeenCalled()
    await seconds(205)
    const body = raise.mock.calls[0]![1]
    expect(body).toMatchObject({ signal: S4, confidence: 0.4 })
    expect(body).not.toHaveProperty('appCategory')
    expect(body).not.toHaveProperty('catalogItemKey')
  })

  it('đang nói vào mic của phòng này thì không có S4', async () => {
    const { monitor, main, audio } = setup()
    const level = createStore(0)
    audio.current = { meetingId: 'm-1', level }
    monitor.enter(MEETING)
    main.idleSeconds = 10_000
    let frame = 0
    const talk = setInterval(() => level.set((frame++ % 40 < 12 ? 0.1 : 0.003) + (frame % 2) * 1e-6), 50)
    await seconds(400)
    expect(activeNudges.get()).toEqual([])
    clearInterval(talk)
    await seconds(310)
    expect(activeNudges.get()).toEqual([S4])
  })

  it('mất mạng: engine vẫn nhắc, cảnh báo gửi một lần khi nối lại', async () => {
    const { monitor, main, raise, api, hub } = setup()
    monitor.enter(MEETING)
    await seconds(1)
    raise.mockRejectedValue(offline)
    api.meeting.mockRejectedValue(offline)
    main.app = YOUTUBE
    await seconds(190)
    expect(activeNudges.get()).toEqual([S1])
    const eventIds = new Set(raise.mock.calls.map(([, body]) => body.clientEventId))
    expect(eventIds.size).toBe(1)
    raise.mockClear()
    raise.mockResolvedValue({ warningId: 'w-1', meetingId: 'm-1' } as WarningDto)
    api.meeting.mockResolvedValue(MEETING)
    hub.options.onResync?.()
    await seconds(60)
    expect(raise).toHaveBeenCalledTimes(1)
    expect(eventIds).toContain(raise.mock.calls[0]![1].clientEventId)
  })
})

describe('tạm dừng', () => {
  it('tự tạm dừng: ngừng đọc cửa sổ ngay, kết thúc cảnh báo, báo server; tiếp tục thì đếm từ đầu', async () => {
    const { monitor, main, calls, api, state } = setup()
    monitor.enter(MEETING)
    main.app = YOUTUBE
    await seconds(185)
    await monitor.pause()
    expect(main.reading).toBe(false)
    expect(state()).toMatchObject({ status: 'self-paused', signals: [] })
    expect(activeNudges.get()).toEqual([])
    await seconds(300)
    expect([...calls].sort()).toEqual([`end ${iso(185)}`, 'pause', 'raise'])
    expect(api.changeSession).toHaveBeenLastCalledWith('s-1', 'pause', iso(185))
    await monitor.resume()
    expect(api.changeSession).toHaveBeenLastCalledWith('s-1', 'resume', iso(485))
    expect(main.reading).toBe(true)
    await seconds(50)
    expect(activeNudges.get()).toEqual([])
    await seconds(15)
    expect(activeNudges.get()).toEqual([S1])
  })

  it('tạm dừng lúc mất mạng vẫn ngừng ngay, sau đó báo server đúng mốc và đúng thứ tự', async () => {
    const { monitor, main, api, calls } = setup()
    monitor.enter(MEETING)
    await seconds(10)
    api.changeSession.mockRejectedValue(offline)
    await monitor.pause()
    expect(main.reading).toBe(false)
    await seconds(5)
    await monitor.resume()
    api.changeSession.mockClear()
    api.changeSession.mockImplementation(async (_, action) => void calls.push(action))
    await seconds(20)
    expect(api.changeSession.mock.calls).toEqual([['s-1', 'pause', iso(10)], ['s-1', 'resume', iso(15)]])
  })

  it('cuộc họp PAUSED: cảnh báo kết thúc ở mốc tạm dừng của server, LIVE lại thì đếm từ đầu', async () => {
    const { monitor, main, end, status, state, api } = setup()
    monitor.enter(MEETING)
    main.app = YOUTUBE
    await seconds(190)
    // startedAt là 600 giây trước T0, nên offset 785 giây là giây 185.
    status('PAUSED', 785_000)
    await seconds(0)
    expect(end).toHaveBeenCalledWith(expect.any(String), iso(185))
    expect(main.reading).toBe(false)
    expect(state().status).toBe('meeting-paused')
    await seconds(600)
    expect(activeNudges.get()).toEqual([])
    status('LIVE', 1_390_000)
    await seconds(0)
    expect(main.reading).toBe(true)
    expect(state().status).toBe('active')
    expect(api.changeSession).not.toHaveBeenCalled()
    await seconds(55)
    expect(activeNudges.get()).toEqual([])
  })

  it('mở lại app khi đang tự tạm dừng thì giữ nguyên; phiên bị server mở lại thì báo tạm dừng lại', async () => {
    const { monitor, bundle, main, state, hub, api } = setup()
    bundle.session.status = 'SELF_PAUSED'
    monitor.enter(MEETING)
    await seconds(10)
    expect(state().status).toBe('self-paused')
    expect(main.start).not.toHaveBeenCalled()
    bundle.session.status = 'ACTIVE'
    hub.options.onResync?.()
    await seconds(1)
    expect(state().status).toBe('self-paused')
    expect(api.changeSession).toHaveBeenCalledWith('s-1', 'pause', iso(10))
  })

  it('server từ chối tạm dừng vì phiên đã đóng: mở lại phiên rồi báo lại, trên máy vẫn tạm dừng', async () => {
    const { monitor, api, state } = setup()
    monitor.enter(MEETING)
    await seconds(10)
    api.changeSession.mockRejectedValueOnce(error('INVALID_STATE', 409))
    await monitor.pause()
    await seconds(5)
    expect(api.openSession).toHaveBeenCalledTimes(2)
    expect(api.changeSession).toHaveBeenCalledTimes(2)
    expect(state().status).toBe('self-paused')
  })
})

describe('tín hiệu không đọc được', () => {
  it('không đọc được cửa sổ quá 10 giây thì tắt S1 và báo server, đọc lại được thì bật lại', async () => {
    const { monitor, main, api, state } = setup()
    main.app = UNKNOWN
    monitor.enter(MEETING)
    await seconds(8)
    expect(api.updateSignals).not.toHaveBeenCalled()
    await seconds(5)
    expect(api.updateSignals).toHaveBeenLastCalledWith('s-1', [S1])
    expect(state()).toMatchObject({ signals: [S4], unavailable: [S1] })
    main.app = ZOOM
    await seconds(4)
    expect(api.updateSignals).toHaveBeenLastCalledWith('s-1', [])
    expect(state()).toMatchObject({ signals: [S1, S4], unavailable: [] })
  })

  it('cuộc họp bật camera: báo S2, S3 không dùng được ngay lúc mở phiên', async () => {
    const { monitor, api, state } = setup({ signals: [S1, 'S2_ABSENT', 'S3_NOT_LOOKING', S4] })
    monitor.enter({ ...MEETING, focusPolicy: { enabled: true, level: 'MEDIUM', cameraEnabled: true } })
    await seconds(5)
    expect(api.openSession.mock.calls[0]![0].unavailableSignals).toEqual(['S2_ABSENT', 'S3_NOT_LOOKING'])
    expect(state()).toMatchObject({ signals: [S1, S4], unavailable: ['S2_ABSENT', 'S3_NOT_LOOKING'] })
    expect(api.updateSignals).not.toHaveBeenCalled()
  })

  it('máy vừa thức dậy không bị coi là mất tín hiệu', async () => {
    const { monitor, api } = setup()
    monitor.enter(MEETING)
    await seconds(4)
    vi.setSystemTime(T0 + 3_600_000)
    await seconds(6)
    expect(api.updateSignals).not.toHaveBeenCalled()
  })

  it('không có phần main (chạy ngoài Electron) thì S1, S4 không chạy', async () => {
    const { monitor, state } = setup({ withoutMain: true })
    monitor.enter(MEETING)
    await seconds(15)
    expect(state()).toMatchObject({ status: 'active', signals: [], unavailable: [S1, S4] })
  })
})

describe('ngừng giám sát', () => {
  it.each([
    ['cuộc họp kết thúc', { kind: 'STATUS_CHANGED', status: 'ENDED' }],
    ['mình rời phòng', { kind: 'PARTICIPANT_LEFT', userId: 'u-1' }],
  ])('%s: gửi mốc kết thúc cảnh báo trước rồi đóng phiên', async (_, message) => {
    const { monitor, main, calls, hub, state, end } = setup()
    monitor.enter(MEETING)
    main.app = YOUTUBE
    await seconds(185)
    // Server trả lời chậm: chưa lưu xong mốc kết thúc thì chưa đóng phiên.
    const save = end.getMockImplementation()!
    end.mockImplementation(async (...args) => {
      await new Promise((resolve) => setTimeout(resolve, 1_000))
      return save(...args)
    })
    hub.deliver({ meetingId: 'm-1', occurredAt: iso(185), ...message })
    expect(main.reading).toBe(false)
    expect(state().status).toBe('off')
    await seconds(1)
    expect(calls).toEqual(['raise', `end ${iso(185)}`, 'close'])
    expect(hub.subscribed).toBe(0)
    main.start.mockClear()
    await seconds(60)
    expect(main.start).not.toHaveBeenCalled()
  })

  it('người khác rời phòng, tin của cuộc họp khác, tin sai dạng thì vẫn giám sát', async () => {
    const { monitor, hub, state } = setup()
    monitor.enter(MEETING)
    await seconds(1)
    hub.deliver({ meetingId: 'm-1', kind: 'PARTICIPANT_LEFT', userId: 'u-2' })
    hub.deliver({ meetingId: 'm-2', kind: 'STATUS_CHANGED', status: 'ENDED' })
    hub.deliver({ kind: 7 })
    hub.deliver(null)
    await seconds(1)
    expect(state().status).toBe('active')
  })

  it('mất quyền topic: REST báo không còn quyền thì ngừng, còn quyền thì đăng ký lại', async () => {
    const { monitor, hub, api, state } = setup()
    monitor.enter(MEETING)
    await seconds(1)
    hub.subscribed = 0
    hub.options.onError?.('FORBIDDEN')
    await seconds(12)
    expect(state().status).toBe('active')
    expect(hub.subscribed).toBe(1)
    api.meeting.mockRejectedValue(error('NOT_FOUND', 404))
    hub.options.onError?.('FORBIDDEN')
    await seconds(0)
    expect(state().status).toBe('off')
  })

  it('vào lại phòng ngay sau khi rời thì không đóng phiên vừa mở lại', async () => {
    const { monitor, hub, api, state } = setup()
    monitor.enter(MEETING)
    await seconds(1)
    hub.deliver({ meetingId: 'm-1', kind: 'PARTICIPANT_LEFT', userId: 'u-1' })
    monitor.enter(MEETING)
    await seconds(5)
    expect(state().status).toBe('active')
    expect(api.changeSession).not.toHaveBeenCalled()
  })

  it('vào cuộc họp khác thì đóng phiên cũ', async () => {
    const { monitor, api, state } = setup()
    monitor.enter(MEETING)
    await seconds(1)
    monitor.enter({ ...MEETING, meetingId: 'm-2', myStatus: 'INVITED' })
    expect(state().meetingId).toBe('m-1')
    monitor.enter({ ...MEETING, meetingId: 'm-2' })
    await seconds(1)
    expect(state().meetingId).toBe('m-2')
    expect(api.changeSession).toHaveBeenCalledWith('s-1', 'close', iso(1))
  })

  it('đăng xuất thì ngừng đọc ngay và không gọi API nữa', async () => {
    const { monitor, main, api, raise, end } = setup()
    monitor.enter(MEETING)
    main.app = YOUTUBE
    await seconds(185)
    monitor.signedOut()
    expect(main.reading).toBe(false)
    const before = [api.meeting, api.openSession, api.changeSession, raise, end].map((call) => call.mock.calls.length)
    await seconds(120)
    expect([api.meeting, api.openSession, api.changeSession, raise, end].map((call) => call.mock.calls.length)).toEqual(before)
  })
})
