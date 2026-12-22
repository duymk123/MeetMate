import type { ForegroundSample } from '@shared/ipc'
import { describe, expect, it } from 'vitest'
import { createFocusEngine, type FocusEngineEvent, type FocusEnginePolicy, type FocusSamples } from './engine'

// Kịch bản ở mục "Kiểm thử" của focus-engine.md. Thời gian tính bằng giây từ 10:00:00.

const T0 = Date.parse('2026-12-15T10:00:00Z')
const at = (seconds: number): number => T0 + seconds * 1000

const SHORT = { nudgeAfterSeconds: 60, warnAfterSeconds: 120 }
const MEDIUM: FocusEnginePolicy = {
  enabledSignals: ['S1_OFF_MEETING_APP', 'S2_ABSENT', 'S3_NOT_LOOKING', 'S4_IDLE_SILENT'],
  thresholds: {
    S1_OFF_MEETING_APP: SHORT,
    S2_ABSENT: SHORT,
    S3_NOT_LOOKING: SHORT,
    S4_IDLE_SILENT: { nudgeAfterSeconds: 300, warnAfterSeconds: 300 },
  },
}

type App = Omit<ForegroundSample, 'at'>
const ZOOM: App = { kind: 'MEETING', category: 'MEETING', itemKey: 'zoom', matchedBy: 'PROCESS' }
const YOUTUBE: App = { kind: 'RESTRICTED', category: 'VIDEO', itemKey: 'youtube', matchedBy: 'TITLE' }
const FACEBOOK: App = { kind: 'RESTRICTED', category: 'SOCIAL', itemKey: 'facebook', matchedBy: 'TITLE' }
const STEAM: App = { kind: 'RESTRICTED', category: 'GAME', itemKey: 'steam', matchedBy: 'PROCESS' }
const TEAM_EXCEPTION: App = { kind: 'ALLOWED', category: 'SOCIAL', itemKey: 'zalo', matchedBy: 'PROCESS' }
const UNLISTED: App = { kind: 'UNLISTED', category: null, itemKey: null, matchedBy: null }

type Face = { facePresent: boolean; yaw?: number; pitch?: number }
type Scene = {
  app?: (second: number) => App
  /** Giây của lần thao tác cuối; mặc định người dùng thao tác liên tục. */
  lastInput?: (second: number) => number
  lastSpeech?: (second: number) => number | null
  face?: (second: number) => Face | null
  micInUse?: boolean
}
type Seen = FocusEngineEvent & { second: number }

function start(policy: FocusEnginePolicy = MEDIUM) {
  let ids = 0
  const engine = createFocusEngine(policy, () => `event-${++ids}`)
  const samples = (second: number, scene: Scene): FocusSamples => {
    // Main đọc cửa sổ và thời gian rảnh tay mỗi 2 giây, idleSeconds là số nguyên.
    const sampledAt = second - (second % 2)
    const face = scene.face?.(second) ?? null
    const speech = scene.lastSpeech?.(second) ?? null
    return {
      foreground: { at: at(second), ...(scene.app?.(second) ?? ZOOM) },
      idle: { at: at(sampledAt), idleSeconds: Math.floor(sampledAt - (scene.lastInput?.(sampledAt) ?? sampledAt)) },
      vision: face && { at: at(second), facePresent: face.facePresent, yaw: face.yaw ?? 0, pitch: face.pitch ?? 0 },
      lastSpeechAt: speech === null ? null : at(speech),
      micInUse: scene.micInUse ?? true,
    }
  }
  return {
    engine,
    samples,
    run(from: number, to: number, scene: Scene): Seen[] {
      const seen: Seen[] = []
      for (let second = from; second <= to; second++) {
        engine.tick(at(second), samples(second, scene)).forEach((event) => seen.push({ ...event, second }))
      }
      return seen
    },
  }
}

describe('S1: ứng dụng ngoài cuộc họp', () => {
  it('ví dụ YouTube: một lời nhắc, một cảnh báo, chuyển sang Zoom 2 giây không làm bộ đếm về 0', () => {
    const seen = start().run(0, 400, {
      app: (second) => (second >= 260 || second === 90 || second === 91 ? ZOOM : YOUTUBE),
    })
    expect(seen).toEqual([
      { second: 60, type: 'NUDGE', signal: 'S1_OFF_MEETING_APP' },
      {
        second: 180,
        type: 'WARNING_RAISED',
        signal: 'S1_OFF_MEETING_APP',
        clientEventId: 'event-1',
        startedAt: at(0),
        appCategory: 'VIDEO',
        catalogItemKey: 'youtube',
        confidence: 0.85,
      },
      { second: 265, type: 'NUDGE_CLEARED', signal: 'S1_OFF_MEETING_APP' },
      { second: 265, type: 'WARNING_ENDED', signal: 'S1_OFF_MEETING_APP', clientEventId: 'event-1', endedAt: at(260) },
    ])
  })

  it('mở YouTube 50 giây rồi quay lại thì không nhắc', () => {
    expect(start().run(0, 600, { app: (second) => (second < 50 ? YOUTUBE : ZOOM) })).toEqual([])
  })

  it('rời YouTube đủ 5 giây rồi mở lại thì đếm từ đầu', () => {
    const seen = start().run(0, 120, { app: (second) => (second >= 50 && second < 56 ? ZOOM : YOUTUBE) })
    expect(seen).toEqual([{ second: 116, type: 'NUDGE', signal: 'S1_OFF_MEETING_APP' }])
  })

  it('ngoại lệ của nhóm và ứng dụng ngoài danh mục không tạo S1', () => {
    expect(start().run(0, 600, { app: () => TEAM_EXCEPTION })).toEqual([])
    expect(start().run(0, 600, { app: () => UNLISTED })).toEqual([])
  })

  it('đổi từ YouTube sang Facebook vẫn là một tín hiệu, cảnh báo ghi ứng dụng đang mở lúc tới ngưỡng', () => {
    const seen = start().run(0, 300, { app: (second) => (second < 100 ? YOUTUBE : FACEBOOK) })
    expect(seen.map((event) => event.type)).toEqual(['NUDGE', 'WARNING_RAISED'])
    expect(seen[1]).toMatchObject({ startedAt: at(0), appCategory: 'SOCIAL', catalogItemKey: 'facebook' })
  })

  it('không đọc được cửa sổ hoặc mẫu cửa sổ quá cũ thì không tạo S1', () => {
    const unknown = start().run(0, 600, { app: () => ({ ...UNLISTED, kind: 'UNKNOWN' }) })
    expect(unknown).toEqual([])
    const { engine, samples } = start()
    const seen = Array.from({ length: 300 }, (_, second) =>
      engine.tick(at(second), { ...samples(second, {}), foreground: { at: at(0), ...YOUTUBE } }),
    ).flat()
    expect(seen).toEqual([])
  })
})

describe('S4: không thao tác, không nói', () => {
  it('nhắc ở phút 5, cảnh báo ở phút 10 tính từ lần thao tác cuối; thao tác lại thì kết thúc ngay', () => {
    const seen = start().run(0, 700, { lastInput: (second) => (second < 20 ? second : second < 660 ? 20 : second) })
    expect(seen).toEqual([
      { second: 320, type: 'NUDGE', signal: 'S4_IDLE_SILENT' },
      {
        second: 620,
        type: 'WARNING_RAISED',
        signal: 'S4_IDLE_SILENT',
        clientEventId: 'event-1',
        startedAt: at(20),
        appCategory: null,
        catalogItemKey: null,
        confidence: 0.6,
      },
      { second: 660, type: 'NUDGE_CLEARED', signal: 'S4_IDLE_SILENT' },
      { second: 660, type: 'WARNING_ENDED', signal: 'S4_IDLE_SILENT', clientEventId: 'event-1', endedAt: at(660) },
    ])
  })

  it('độ tin cậy: S1 theo tên tiến trình chắc hơn theo tiêu đề, S4 có mic chắc hơn không có mic', () => {
    const confidence = (scene: Scene): number[] =>
      start().run(0, 700, scene).flatMap((event) => (event.type === 'WARNING_RAISED' ? [event.confidence] : []))
    expect(confidence({ app: () => STEAM })).toEqual([0.95])
    expect(confidence({ app: () => YOUTUBE })).toEqual([0.85])
    expect(confidence({ lastInput: () => 0 })).toEqual([0.6])
    expect(confidence({ lastInput: () => 0, micInUse: false })).toEqual([0.4])
  })

  it('mốc thao tác lẻ giây không làm bộ đếm về 0', () => {
    // Từ giây 400 nhịp đọc lệch 0,9 giây: mốc thao tác tính ra thành 0,9 thay vì 0 dù không ai chạm máy.
    const { engine, samples } = start()
    const types = Array.from({ length: 621 }, (_, second) => {
      const now = at(second) + (second < 400 ? 0 : 900)
      return engine.tick(now, { ...samples(second, {}), idle: { at: now, idleSeconds: Math.floor((now - T0) / 1000) } })
    }).flat().map((event) => event.type)
    expect(types).toEqual(['NUDGE', 'WARNING_RAISED'])
  })

  it('đang nói thì không đếm dù không chạm máy', () => {
    expect(start().run(0, 900, { lastInput: () => 0, lastSpeech: (second) => second - (second % 60) })).toEqual([])
  })

  it('xem YouTube không thao tác 15 phút chỉ có S1; tắt video xong S4 mới bắt đầu đếm', () => {
    const { run } = start()
    const watching = run(0, 900, { app: () => YOUTUBE, lastInput: () => 0 })
    expect(watching.map((event) => event.signal)).toEqual(['S1_OFF_MEETING_APP', 'S1_OFF_MEETING_APP'])
    const after = run(901, 1300, { app: () => UNLISTED, lastInput: () => 0 })
    expect(after.filter((event) => event.signal === 'S4_IDLE_SILENT')).toEqual([
      { second: 1200, type: 'NUDGE', signal: 'S4_IDLE_SILENT' },
    ])
  })

  it('bấm "Tôi đang nghe" ở phút 6 thì S4 đếm lại từ lúc bấm', () => {
    const { engine, run } = start()
    const idle: Scene = { lastInput: () => 0 }
    expect(run(0, 360, idle)).toEqual([{ second: 300, type: 'NUDGE', signal: 'S4_IDLE_SILENT' }])
    expect(engine.confirmListening(at(360))).toEqual([{ type: 'NUDGE_CLEARED', signal: 'S4_IDLE_SILENT' }])
    expect(run(361, 659, idle)).toEqual([])
    expect(run(660, 660, idle)).toEqual([{ second: 660, type: 'NUDGE', signal: 'S4_IDLE_SILENT' }])
  })

  it('"Tôi đang nghe" không tác dụng với S1', () => {
    const { engine, run } = start()
    run(0, 100, { app: () => YOUTUBE })
    expect(engine.confirmListening(at(100))).toEqual([])
    expect(run(101, 180, { app: () => YOUTUBE }).map((event) => event.type)).toEqual(['WARNING_RAISED'])
  })
})

describe('S2, S3: camera', () => {
  it('không thấy khuôn mặt là S2, không kèm S3', () => {
    const seen = start().run(0, 200, { face: () => ({ facePresent: false, yaw: 90 }) })
    expect(seen.map((event) => [event.type, event.signal])).toEqual([
      ['NUDGE', 'S2_ABSENT'],
      ['WARNING_RAISED', 'S2_ABSENT'],
    ])
  })

  it('quay quá 35 độ ngang hoặc 25 độ dọc là S3', () => {
    const signals = (face: Face) => start().run(0, 100, { face: () => face }).map((event) => event.signal)
    expect(signals({ facePresent: true, yaw: -36 })).toEqual(['S3_NOT_LOOKING'])
    expect(signals({ facePresent: true, pitch: 26 })).toEqual(['S3_NOT_LOOKING'])
    expect(signals({ facePresent: true, yaw: 35, pitch: -25 })).toEqual([])
  })

  it('độ tin cậy là tỉ lệ nhịp khớp điều kiện trong lượt đếm', () => {
    const confidence = (face: (second: number) => Face) =>
      start().run(0, 200, { face }).find((event) => event.type === 'WARNING_RAISED')
    expect(confidence(() => ({ facePresent: false }))).toMatchObject({ signal: 'S2_ABSENT', confidence: 1 })
    // Cứ 4 giây có 1 giây quay lại màn hình: chưa đủ 5 giây để hết tín hiệu, nhưng kém chắc hơn.
    const sometimes = (away: Face) => (second: number) => (second % 4 === 3 ? { facePresent: true } : away)
    expect(confidence(sometimes({ facePresent: false }))).toMatchObject({ signal: 'S2_ABSENT', confidence: 0.75 })
    expect(confidence(sometimes({ facePresent: true, yaw: 60 }))).toMatchObject({ signal: 'S3_NOT_LOOKING', confidence: 0.75 })
  })

  describe('ngưỡng 10 giây, cảnh báo cùng lúc với nhắc (V14)', () => {
    const now = { nudgeAfterSeconds: 10, warnAfterSeconds: 0 }
    const policy = { ...MEDIUM, thresholds: { ...MEDIUM.thresholds, S2_ABSENT: now, S3_NOT_LOOKING: now } }
    const seen = (face: (second: number) => Face, until = 60) =>
      start(policy).run(0, until, { face }).map((event) => [event.second, event.type, event.signal])

    it('không thấy mặt đủ 10 giây thì nhắc và cảnh báo ở cùng nhịp', () => {
      expect(seen(() => ({ facePresent: false }))).toEqual([
        [10, 'NUDGE', 'S2_ABSENT'],
        [10, 'WARNING_RAISED', 'S2_ABSENT'],
      ])
    })

    it('liếc đi vài giây rồi nhìn lại thì các lần liếc không cộng dồn', () => {
      expect(seen((second) => ({ facePresent: true, yaw: second % 10 < 6 ? 60 : 0 }))).toEqual([])
    })

    it('một khung hình nhận nhầm không làm đếm lại', () => {
      expect(seen((second) => ({ facePresent: second === 5 }), 12)).toEqual([
        [10, 'NUDGE', 'S2_ABSENT'],
        [10, 'WARNING_RAISED', 'S2_ABSENT'],
      ])
    })

    it('quay đầu nhiều nên mặt lúc thấy lúc không: vẫn cảnh báo', () => {
      const flicker = seen((second) => ({ facePresent: second % 6 < 3, yaw: 70 }), 14)
      expect(flicker.some(([, type]) => type === 'WARNING_RAISED')).toBe(true)
    })
  })

  it('chưa có hình camera thì không phát S2, S3', () => {
    expect(start().run(0, 200, { face: () => null })).toEqual([])
  })

  it('mất quyền camera giữa họp: cảnh báo S2 đang mở kết thúc, S2 không đếm nữa', () => {
    const { engine, run } = start()
    const away: Scene = { face: () => ({ facePresent: false }) }
    run(0, 200, away)
    expect(engine.setUnavailable(['S2_ABSENT', 'S3_NOT_LOOKING'], at(201))).toEqual([
      { type: 'NUDGE_CLEARED', signal: 'S2_ABSENT' },
      { type: 'WARNING_ENDED', signal: 'S2_ABSENT', clientEventId: 'event-1', endedAt: at(201) },
    ])
    expect(run(202, 600, away)).toEqual([])
  })

  it('tín hiệu không có trong chính sách thì không chạy', () => {
    const { run } = start({ ...MEDIUM, enabledSignals: ['S1_OFF_MEETING_APP', 'S4_IDLE_SILENT'] })
    expect(run(0, 600, { face: () => ({ facePresent: false }) })).toEqual([])
  })
})

describe('tạm dừng và ngắt quãng', () => {
  it('PAUSED lúc có cảnh báo mở: kết thúc bằng mốc tạm dừng, LIVE lại thì đếm từ đầu', () => {
    const { engine, run } = start()
    const idleOnYoutube: Scene = { app: () => YOUTUBE, lastInput: () => 0 }
    run(0, 200, idleOnYoutube)
    expect(engine.stop(at(200))).toEqual([
      { type: 'NUDGE_CLEARED', signal: 'S1_OFF_MEETING_APP' },
      { type: 'WARNING_ENDED', signal: 'S1_OFF_MEETING_APP', clientEventId: 'event-1', endedAt: at(200) },
    ])
    expect(run(900, 1100, idleOnYoutube)).toMatchObject([
      { second: 960, type: 'NUDGE' },
      { second: 1080, type: 'WARNING_RAISED', clientEventId: 'event-2', startedAt: at(900) },
    ])
  })

  it('im lặng trong lúc tạm dừng không tính vào S4', () => {
    const { engine, run } = start()
    run(0, 100, { lastInput: () => 0 })
    engine.stop(at(100))
    expect(run(1000, 1299, { lastInput: () => 0 })).toEqual([])
    expect(run(1300, 1300, { lastInput: () => 0 })).toEqual([{ second: 1300, type: 'NUDGE', signal: 'S4_IDLE_SILENT' }])
  })

  it('tạm dừng trong 5 giây vừa quay lại cuộc họp thì lấy mốc quay lại', () => {
    const { engine, run } = start()
    run(0, 203, { app: (second) => (second < 200 ? YOUTUBE : ZOOM) })
    expect(engine.stop(at(204))).toContainEqual(
      { type: 'WARNING_ENDED', signal: 'S1_OFF_MEETING_APP', clientEventId: 'event-1', endedAt: at(200) },
    )
  })

  it('máy ngủ giữa chừng: kết thúc ở nhịp cuối trước khi ngủ, không tính thời gian ngủ', () => {
    const { run } = start()
    run(0, 200, { app: () => YOUTUBE })
    const awake = run(4000, 4060, { app: () => YOUTUBE })
    expect(awake).toEqual([
      { second: 4000, type: 'NUDGE_CLEARED', signal: 'S1_OFF_MEETING_APP' },
      { second: 4000, type: 'WARNING_ENDED', signal: 'S1_OFF_MEETING_APP', clientEventId: 'event-1', endedAt: at(200) },
      { second: 4060, type: 'NUDGE', signal: 'S1_OFF_MEETING_APP' },
    ])
  })
})
