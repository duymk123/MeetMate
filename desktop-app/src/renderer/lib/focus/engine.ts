import type { ForegroundSample, IdleSample } from '@shared/ipc'
import type { AppCategory, SignalType } from '@/lib/api/focus'
import type { HeadPose } from '@/lib/focus/head-pose'

// FocusEngine (mục "Tín hiệu", "Bộ đếm và ngưỡng" của focus-engine.md). Nhận đồng hồ và mẫu tín hiệu từ ngoài, trả
// sự kiện; không đọc cửa sổ, camera, mic, không gọi API, không ghi log. Bên gọi chạy `tick` mỗi giây với mẫu mới nhất
// của từng nguồn. Mọi mốc là epoch ms theo cùng một đồng hồ đã hiệu chỉnh.

/** Kết quả nhận diện khuôn mặt trên khung hình camera mới nhất (lib/focus/camera.ts). */
export type VisionSample = { at: number } & HeadPose

/** Mẫu mới nhất của từng nguồn; `null` khi nguồn không chạy hoặc chưa có mẫu. */
export type FocusSamples = {
  foreground: ForegroundSample | null
  idle: Pick<IdleSample, 'at' | 'idleSeconds'> | null
  vision: VisionSample | null
  /** Lần nói gần nhất; `null` khi chưa nói hoặc máy không thu mic. */
  lastSpeechAt: number | null
  /** Máy đang thu mic. Không thu thì S4 chỉ dựa vào thao tác, độ tin cậy thấp hơn. */
  micInUse: boolean
}

/** Phần bộ đếm cần trong `LockedPolicy` của OpenAPI focus-service. */
export type FocusEnginePolicy = {
  enabledSignals: readonly SignalType[]
  thresholds: Partial<Record<SignalType, { nudgeAfterSeconds: number; warnAfterSeconds: number }>>
}

export type FocusEngineEvent =
  /** Tới ngưỡng nhắc. Chỉ hiện trên máy, không gửi server (FE-3). */
  | { type: 'NUDGE'; signal: SignalType }
  /** Tín hiệu đã nhắc kết thúc: bỏ lời nhắc. */
  | { type: 'NUDGE_CLEARED'; signal: SignalType }
  /** Tới ngưỡng cảnh báo (UC-FOCUS-04). `appCategory`, `catalogItemKey` chỉ có với S1. `confidence` từ 0 đến 1. */
  | {
      type: 'WARNING_RAISED'
      signal: SignalType
      clientEventId: string
      startedAt: number
      appCategory: AppCategory | null
      catalogItemKey: string | null
      confidence: number
    }
  | { type: 'WARNING_ENDED'; signal: SignalType; clientEventId: string; endedAt: number }

export interface FocusEngine {
  tick(now: number, samples: FocusSamples): FocusEngineEvent[]
  /** Nút "Tôi đang nghe": đưa bộ đếm S4 về 0, không tác dụng với S1, S2, S3 (UC-FOCUS-03 A1). */
  confirmListening(at: number): FocusEngineEvent[]
  /** Danh sách đầy đủ tín hiệu không đọc được, như `unavailableSignals` của phiên giám sát. */
  setUnavailable(signals: readonly SignalType[], at: number): FocusEngineEvent[]
  /** Cuộc họp `PAUSED`, tự tạm dừng, rời phòng: kết thúc mọi tín hiệu. `tick` lần sau đếm lại từ đầu. */
  stop(at: number): FocusEngineEvent[]
}

const CLEAR_AFTER_MS = 5_000
/** S2, S3 chưa tới ngưỡng nhắc mà nhìn lại màn hình chừng này thì đếm lại: ngưỡng chỉ 10 giây nên không gộp các lần liếc. */
const LOOKED_BACK_MS = 2_000
/** Mẫu cũ hơn chừng này coi như không biết, không phát tín hiệu (FE-4). */
const STALE_AFTER_MS = 10_000
/** Hai nhịp cách nhau quá chừng này là máy vừa ngủ hoặc app bị treo: không tính khoảng đó. */
const MAX_TICK_GAP_MS = 10_000
/** `idleSeconds` là số giây nguyên nên mốc thao tác tính ra xê dịch dù người dùng không chạm máy. */
const ACTIVITY_JITTER_MS = 2_000
const MAX_YAW_DEGREES = 35
const MAX_PITCH_DEGREES = 25

const S1 = 'S1_OFF_MEETING_APP'
const S2 = 'S2_ABSENT'
const S3 = 'S3_NOT_LOOKING'
const S4 = 'S4_IDLE_SILENT'

/** Khung hình đang cho thấy tín hiệu nào: không thấy mặt là S2, quay đi là S3, đang nhìn màn hình là `null`. */
export function cameraSignal(pose: HeadPose): typeof S2 | typeof S3 | null {
  if (!pose.facePresent) return S2
  return Math.abs(pose.yaw) > MAX_YAW_DEGREES || Math.abs(pose.pitch) > MAX_PITCH_DEGREES ? S3 : null
}

/** Có bản ghi là Counting, có `nudgedAt` là Nudged, có `clientEventId` là Warned; không có bản ghi là Clear. */
type Counter = {
  startedAt: number
  nudgedAt: number | null
  clientEventId: string | null
  /** Lúc điều kiện bắt đầu sai; chưa đủ CLEAR_AFTER_MS thì lượt đếm còn giữ. */
  falseSince: number | null
  /** Số nhịp của lượt đếm, và số nhịp điều kiện đúng. */
  ticks: number
  hits: number
}

/** Bảng "Độ tin cậy" của focus-engine.md. Giá trị khởi đầu, cần đo. */
const CONFIDENCE = {
  processName: 0.95,
  windowTitle: 0.85,
  idleWithMic: 0.6,
  idleOnly: 0.4,
}

/** S2, S3: tỉ lệ nhịp mà khung hình khớp điều kiện trong lượt đếm. Làm tròn 2 chữ số. */
const hitRatio = ({ hits, ticks }: Counter): number => Math.round((hits / ticks) * 100) / 100

function fresh<T extends { at: number }>(sample: T | null, now: number): T | null {
  return sample && now - sample.at <= STALE_AFTER_MS ? sample : null
}

export function createFocusEngine(policy: FocusEnginePolicy, newEventId: () => string): FocusEngine {
  const counters = new Map<SignalType, Counter>()
  let unavailable: ReadonlySet<SignalType> = new Set()
  let lastTickAt: number | null = null
  /** Nhịp đầu tiên của lượt chạy này. Im lặng trước mốc này không tính vào S4. */
  let runningSince: number | null = null
  let offAppUntil: number | null = null
  let listeningAt: number | null = null

  const enabled = (signal: SignalType): boolean =>
    policy.enabledSignals.includes(signal) && !unavailable.has(signal)

  function finish(signal: SignalType, at: number): FocusEngineEvent[] {
    const counter = counters.get(signal)
    if (!counter) return []
    counters.delete(signal)
    const events: FocusEngineEvent[] = []
    if (counter.nudgedAt !== null) events.push({ type: 'NUDGE_CLEARED', signal })
    if (counter.clientEventId !== null) {
      const endedAt = Math.max(counter.startedAt, counter.falseSince ?? at)
      events.push({ type: 'WARNING_ENDED', signal, clientEventId: counter.clientEventId, endedAt })
    }
    return events
  }

  function stop(at: number): FocusEngineEvent[] {
    const events = [...counters.keys()].flatMap((signal) => finish(signal, at))
    lastTickAt = null
    runningSince = null
    offAppUntil = null
    listeningAt = null
    return events
  }

  /**
   * Một nhịp của một tín hiệu. `startAt`: mốc bắt đầu nếu nhịp này mở lượt đếm mới. `confidence`: độ tin cậy nếu nhịp
   * này tới ngưỡng cảnh báo, số cố định hoặc tính từ lượt đếm.
   */
  function advance(
    signal: SignalType,
    active: boolean,
    startAt: number,
    now: number,
    confidence: number | ((counter: Counter) => number),
    app: ForegroundSample | null = null,
    /** Điều kiện sai bao lâu thì bỏ lượt đếm chưa tới ngưỡng nhắc. */
    resetAfterMs = CLEAR_AFTER_MS,
  ): FocusEngineEvent[] {
    let counter = counters.get(signal)
    if (!active) {
      if (!counter) return []
      counter.ticks += 1
      counter.falseSince ??= now
      const clearAfter = counter.nudgedAt === null ? resetAfterMs : CLEAR_AFTER_MS
      return now - counter.falseSince >= clearAfter ? finish(signal, counter.falseSince) : []
    }
    const threshold = policy.thresholds[signal]
    if (!threshold) return []
    if (!counter) {
      counter = { startedAt: startAt, nudgedAt: null, clientEventId: null, falseSince: null, ticks: 0, hits: 0 }
      counters.set(signal, counter)
    }
    counter.falseSince = null
    counter.ticks += 1
    counter.hits += 1
    const events: FocusEngineEvent[] = []
    if (counter.nudgedAt === null) {
      if (now - counter.startedAt < threshold.nudgeAfterSeconds * 1000) return []
      counter.nudgedAt = now
      events.push({ type: 'NUDGE', signal })
      // Ngưỡng cảnh báo thêm là 0: cảnh báo cùng nhịp với lời nhắc (S2, S3 theo V14).
      if (threshold.warnAfterSeconds > 0) return events
    }
    if (counter.clientEventId !== null || now - counter.nudgedAt < threshold.warnAfterSeconds * 1000) return []
    counter.clientEventId = newEventId()
    events.push({
      type: 'WARNING_RAISED',
      signal,
      clientEventId: counter.clientEventId,
      startedAt: counter.startedAt,
      appCategory: app?.category ?? null,
      catalogItemKey: app?.itemKey ?? null,
      confidence: typeof confidence === 'number' ? confidence : confidence(counter),
    })
    return events
  }

  return {
    stop,

    tick(now, samples) {
      const events: FocusEngineEvent[] = []
      if (lastTickAt !== null && (now < lastTickAt || now - lastTickAt > MAX_TICK_GAP_MS)) {
        events.push(...stop(lastTickAt))
      }
      lastTickAt = now
      runningSince ??= now

      const foreground = fresh(samples.foreground, now)
      const offApp = enabled(S1) && foreground?.kind === 'RESTRICTED'
      const recognized = foreground?.matchedBy === 'PROCESS' ? CONFIDENCE.processName : CONFIDENCE.windowTitle
      events.push(...advance(S1, offApp, now, now, recognized, foreground))
      if (offApp) offAppUntil = now

      const vision = fresh(samples.vision, now)
      const seen = vision && cameraSignal(vision)
      // Quay đầu nhiều thì khuôn mặt lúc thấy lúc không: S2, S3 đổi qua lại không phải là đã nhìn lại màn hình.
      const reset = vision && seen === null ? LOOKED_BACK_MS : CLEAR_AFTER_MS
      events.push(...advance(S2, enabled(S2) && seen === S2, now, now, hitRatio, null, reset))
      events.push(...advance(S3, enabled(S3) && seen === S3, now, now, hitRatio, null, reset))

      const idle = fresh(samples.idle, now)
      const lastActivityAt = Math.min(
        now,
        Math.max(
          idle ? idle.at - idle.idleSeconds * 1000 : -Infinity,
          samples.lastSpeechAt ?? -Infinity,
          listeningAt ?? -Infinity,
        ),
      )
      // Thao tác hoặc nói là S4 kết thúc ngay, không chờ CLEAR_AFTER_MS: S4 luôn đếm từ lần hoạt động cuối.
      const silent = counters.get(S4)
      if (silent && lastActivityAt > silent.startedAt + ACTIVITY_JITTER_MS) events.push(...finish(S4, lastActivityAt))
      // Khoảng S1 đúng không tính vào S4, để tắt video xong không bị cảnh báo lần hai cho cùng khoảng đó.
      const silentSince = Math.max(lastActivityAt, runningSince, offAppUntil ?? -Infinity)
      const inactive = enabled(S4) && idle !== null && !offApp
      const sureness = samples.micInUse ? CONFIDENCE.idleWithMic : CONFIDENCE.idleOnly
      events.push(...advance(S4, inactive, silentSince, now, sureness))
      return events
    },

    confirmListening(at) {
      listeningAt = at
      return finish(S4, at)
    },

    setUnavailable(signals, at) {
      unavailable = new Set(signals)
      return signals.flatMap((signal) => finish(signal, at))
    },
  }
}
