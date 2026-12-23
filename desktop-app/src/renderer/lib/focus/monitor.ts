import type { ForegroundSample, IdleSample, MeetmateFocusApi } from '@shared/ipc'
import { clockOffsetFrom } from '@/audio/clock'
import { activeAudioSession, type AudioSession } from '@/audio/session'
import { watchSpeech, type SpeechActivity } from '@/audio/speech-activity'
import type { ResponseInfo } from '@/lib/api/client'
import { ApiError } from '@/lib/api/errors'
import {
  focusApi,
  type AppCatalog,
  type FocusSessionBundle,
  type LockedPolicy,
  type MonitoredMeeting,
  type OpenSessionBody,
  type RaiseWarningBody,
  type SignalType,
} from '@/lib/api/focus'
import { unwrapIpc } from '@/lib/auth/bridge'
import { session } from '@/lib/auth/session'
import { call } from '@/lib/call/call'
import { focusBridge } from '@/lib/desktop'
import { createCameraWatch, openCamera, type CameraProblem, type CameraSample, type CameraWatch } from '@/lib/focus/camera'
import { cameraSignal, createFocusEngine, type FocusEngine, type FocusEngineEvent } from '@/lib/focus/engine'
import { showNudges } from '@/lib/focus/nudges'
import { createWarningOutbox, type WarningOutbox, type WarningSaved } from '@/lib/focus/outbox'
import { realtime } from '@/lib/realtime/connection'
import { meetingStateTopic, parseMeetingState } from '@/lib/realtime/meeting-state'
import type { Realtime } from '@/lib/realtime/realtime'
import { createStore, type ReadableStore } from '@/lib/store'

// Giám sát tập trung của cuộc họp đang tham gia (mục "Vòng đời phiên giám sát" của focus-engine.md, UC-FOCUS-02,
// UC-FOCUS-04). Chạy ở mức app: SCR-11 gọi `enter`, sau đó chuyển màn hình không làm ngừng. Tự ngừng khi cuộc họp kết
// thúc, rời phòng, mất quyền hoặc đăng xuất. Không tự vào phòng hay đồng ý điều khoản thay người dùng.

const TICK_MS = 1_000
/** Chờ giữa các lần mở phiên. `INVALID_STATE` ngay sau khi cuộc họp bắt đầu thường hết sau vài giây. */
const RETRY_DELAYS_MS = [3_000, 3_000, 5_000, 10_000, 20_000, 30_000]
/** Bấy nhiêu lần `INVALID_STATE` đầu chưa báo lỗi cho người dùng. */
const QUIET_ATTEMPTS = 3
/** Không có mẫu đọc được trong chừng này thì báo server tín hiệu đó không chạy (UC-FOCUS-02 E1, E2). */
const SIGNAL_LOST_MS = 10_000
/** Hai nhịp cách nhau quá chừng này là máy vừa ngủ: mẫu cũ không có nghĩa là mất tín hiệu. */
const SLEEP_GAP_MS = 5_000
const RESEND_MS = 15_000

const S1 = 'S1_OFF_MEETING_APP'
const S4 = 'S4_IDLE_SILENT'
const CAMERA_SIGNALS: readonly SignalType[] = ['S2_ABSENT', 'S3_NOT_LOOKING']

export type FocusMonitorStatus =
  | 'off'
  /** Đã vào phòng, cuộc họp chưa bắt đầu. */
  | 'waiting'
  | 'opening'
  | 'active'
  | 'self-paused'
  | 'meeting-paused'
  /** Chưa mở được phiên, đang tự thử lại. */
  | 'error'

export type CameraAttention = 'unknown' | 'looking' | 'S2_ABSENT' | 'S3_NOT_LOOKING'

export type FocusMonitorState = {
  status: FocusMonitorStatus
  meetingId: string | null
  /** Tín hiệu đang chạy trên máy này. */
  signals: readonly SignalType[]
  /** Tín hiệu cuộc họp bật nhưng máy này không đọc được. */
  unavailable: readonly SignalType[]
  /** Đang dùng camera để giám sát: cuộc họp bật camera và giám sát đang chạy. */
  camera: boolean
  /** Lý do S2, S3 không chạy; `null` khi camera chạy hoặc cuộc họp không dùng camera. */
  cameraProblem: CameraProblem | null
  /** Hình camera để vẽ ô "Camera của bạn" trên máy này. */
  cameraStream: MediaStream | null
  /** Khung hình mới nhất cho thấy gì, chưa tính ngưỡng. `unknown`: chưa có khung hình. */
  attention: CameraAttention
  error: string | null
}

const OFF: FocusMonitorState = {
  status: 'off',
  meetingId: null,
  signals: [],
  unavailable: [],
  camera: false,
  cameraProblem: null,
  cameraStream: null,
  attention: 'unknown',
  error: null,
}

export interface FocusMonitorDeps {
  api: {
    meeting(meetingId: string): Promise<MonitoredMeeting>
    openSession(body: OpenSessionBody, onResponse: (info: ResponseInfo) => void): Promise<FocusSessionBundle>
    updateSignals(sessionId: string, unavailable: SignalType[]): Promise<unknown>
    changeSession(sessionId: string, action: 'pause' | 'resume' | 'close', at: string): Promise<unknown>
    appCatalog(): Promise<AppCatalog>
  }
  outbox: WarningOutbox
  realtime: Pick<Realtime, 'subscribe'>
  bridge(): MeetmateFocusApi | undefined
  audioSession(): Pick<AudioSession, 'meetingId' | 'level'> | null
  createCamera(): CameraWatch
  /** Đang chia sẻ màn hình trong cuộc gọi của MeetMate. */
  sharingScreen(): boolean
  userId(): string | null
}

export interface FocusMonitor {
  state: ReadableStore<FocusMonitorState>
  /** Gọi với mỗi lần tải được cuộc họp ở SCR-11. Không đủ điều kiện giám sát hoặc đang giám sát rồi thì không làm gì. */
  enter(meeting: MonitoredMeeting): void
  /** Tự tạm dừng (UC-FOCUS-02 A1): ngừng ngay trên máy, rồi báo server; mất mạng thì báo lại sau với đúng mốc đã bấm. */
  pause(): Promise<void>
  resume(): Promise<void>
  /** Nút "Thử lại" khi chưa mở được phiên. */
  retry(): void
  /** Nút "Thử lại camera" khi S2, S3 không chạy. */
  retryCamera(): Promise<void>
  /** Nút "Tôi đang nghe" của lời nhắc S4 (UC-FOCUS-03 A1). */
  confirmListening(): void
  /** Đăng xuất: ngừng ngay, không gọi API vì không còn token. */
  signedOut(): void
}

type Opened = { sessionId: string; policy: LockedPolicy; catalogVersion: number; engine: FocusEngine }
type SessionChange = { action: 'pause' | 'resume'; at: number }

/** Một lần giám sát một cuộc họp, từ `enter` tới khi ngừng. */
type Run = {
  meetingId: string
  /** `MeetingDetail.startedAt`, epoch ms, để đổi `offsetMs` của mốc tạm dừng. */
  startedAt: number | null
  /** Cộng vào giờ máy để ra giờ server. */
  clockOffset: number
  opened: Opened | null
  waiting: boolean
  meetingPaused: boolean
  selfPaused: boolean
  error: string | null

  syncing: boolean
  syncAgain: boolean
  attempts: number
  /** Lúc (giờ máy) nhịp sau phải làm lại việc chưa xong; `null` khi không có việc. */
  syncAt: number | null
  subscribeAt: number
  readAt: number
  reportAt: number
  changeAt: number

  unsubscribe: (() => void) | null
  stopInputs: (() => void) | null
  foreground: ForegroundSample | null
  idle: IdleSample | null
  /** Lần cuối đọc được cửa sổ, thời gian không thao tác. */
  foregroundSeenAt: number
  idleSeenAt: number
  lastSpeechAt: number | null
  lastTickAt: number

  camera: CameraWatch
  cameraProblem: CameraProblem | null
  cameraStream: MediaStream | null
  attention: CameraAttention
  unavailable: SignalType[]
  /** Danh sách server đang giữ. */
  reported: string
  reporting: boolean
  changes: SessionChange[]
  changing: Promise<void> | null
}

const iso = (at: number): string => new Date(at).toISOString()

/** Không còn quyền, không bật giám sát, chưa đồng ý: ngừng hẳn, không thử lại. */
function isDenied(error: unknown): boolean {
  return (
    error instanceof ApiError &&
    ([401, 403, 404, 410].includes(error.status) || ['FOCUS_NOT_ENABLED', 'CONSENT_REQUIRED'].includes(error.code))
  )
}

function canMonitor(meeting: MonitoredMeeting): boolean {
  return (
    meeting.focusPolicy.enabled &&
    meeting.myStatus === 'JOINED' &&
    meeting.consentRequired === false &&
    ['SCHEDULED', 'LIVE', 'PAUSED'].includes(meeting.status)
  )
}

export function createFocusMonitor(deps: FocusMonitorDeps): FocusMonitor {
  const state = createStore<FocusMonitorState>(OFF)
  let current: Run | null = null
  let timer: ReturnType<typeof setInterval> | null = null
  let speech: { level: ReadableStore<number>; activity: SpeechActivity } | null = null

  const serverNow = (run: Run): number => Date.now() + run.clockOffset

  function publish(run: Run): void {
    if (current !== run) return
    const status: FocusMonitorStatus = run.opened
      ? run.selfPaused
        ? 'self-paused'
        : run.meetingPaused
          ? 'meeting-paused'
          : 'active'
      : run.meetingPaused
        ? 'meeting-paused'
        : run.waiting
          ? 'waiting'
          : run.error
            ? 'error'
            : 'opening'
    state.set({
      status,
      meetingId: run.meetingId,
      signals: status === 'active' ? (run.opened?.policy.enabledSignals.filter((s) => !run.unavailable.includes(s)) ?? []) : [],
      unavailable: run.unavailable,
      camera: status === 'active' && run.opened?.policy.cameraEnabled === true,
      cameraProblem: status === 'active' ? run.cameraProblem : null,
      cameraStream: status === 'active' ? run.cameraStream : null,
      attention: status === 'active' ? run.attention : 'unknown',
      error: status === 'error' ? run.error : null,
    })
  }

  // Engine và outbox

  function handle(run: Run, events: readonly FocusEngineEvent[]): void {
    if (!run.opened || !events.length) return
    showNudges(events)
    for (const event of events) {
      if (event.type === 'WARNING_ENDED') deps.outbox.end(event.clientEventId, event.endedAt)
      if (event.type !== 'WARNING_RAISED') continue
      const warning: RaiseWarningBody = {
        clientEventId: event.clientEventId,
        signal: event.signal,
        startedAt: iso(event.startedAt),
        confidence: event.confidence,
      }
      if (event.appCategory) warning.appCategory = event.appCategory
      if (event.catalogItemKey) warning.catalogItemKey = event.catalogItemKey
      deps.outbox.raise(run.opened.sessionId, warning, serverNow(run))
    }
  }

  // Đọc tín hiệu

  async function startReading(run: Run): Promise<void> {
    if (!run.opened || run.stopInputs || run.selfPaused || run.meetingPaused) return
    const { opened } = run
    const now = serverNow(run)
    run.foregroundSeenAt = now
    run.idleSeenAt = now
    // Cuộc họp tắt camera thì không mở camera, không nạp MediaPipe (C05).
    if (opened.policy.cameraEnabled) run.camera.start()
    const bridge = deps.bridge()
    if (!bridge) {
      run.stopInputs = () => undefined
      return
    }
    const offForeground = bridge.onForeground((sample) => {
      run.foreground = { ...sample, at: sample.at + run.clockOffset }
      if (sample.kind !== 'UNKNOWN') run.foregroundSeenAt = run.foreground.at
    })
    const offIdle = bridge.onIdle((sample) => {
      run.idle = { ...sample, at: sample.at + run.clockOffset }
      run.idleSeenAt = run.idle.at
    })
    const stopInputs = (): void => {
      offForeground()
      offIdle()
      void bridge.stop()
    }
    run.stopInputs = stopInputs
    const start = async (): Promise<boolean> =>
      unwrapIpc(
        await bridge.start({
          sessionId: opened.sessionId,
          catalogVersion: opened.catalogVersion,
          appExceptions: opened.policy.appExceptions,
        }),
      ).started
    try {
      if (await start()) return
      const catalog = await deps.api.appCatalog()
      await bridge.updateCatalog(catalog)
      opened.catalogVersion = catalog.catalogVersion
      // Trong lúc tải danh mục có thể đã tạm dừng hoặc rời phòng.
      if (run.stopInputs === stopInputs) await start()
    } catch {
      // Chưa tải được danh mục: nhịp sau thử lại. Quá SIGNAL_LOST_MS thì server biết S1, S4 chưa chạy.
      if (run.stopInputs !== stopInputs) return
      run.stopInputs = null
      stopInputs()
      run.readAt = Date.now() + RESEND_MS
    }
  }

  /** Ngừng đếm, ngừng đọc cửa sổ, tắt camera. Tín hiệu đang chạy kết thúc ở `at`. */
  function halt(run: Run, at: number): void {
    if (run.opened) handle(run, run.opened.engine.stop(at))
    run.stopInputs?.()
    run.stopInputs = null
    run.camera.stop()
    run.cameraStream = null
    run.attention = 'unknown'
    run.foreground = null
    run.idle = null
    run.lastSpeechAt = null
    speech?.activity.stop()
    speech = null
  }

  /** Lần nói gần nhất theo luồng mic SCR-11 đang mở; mic mở, đóng giữa chừng thì nghe lại từ luồng mới. */
  function followMic(run: Run): boolean {
    const audio = deps.audioSession()
    const level = audio?.meetingId === run.meetingId ? audio.level : null
    if (speech && speech.level !== level) {
      speech.activity.stop()
      speech = null
    }
    if (level) speech ??= { level, activity: watchSpeech(level) }
    const heardAt = speech?.activity.lastSpeechAt()
    if (heardAt != null) run.lastSpeechAt = heardAt + run.clockOffset
    return level !== null
  }

  /** Tín hiệu máy này không đo được: không có camera, không đọc được cửa sổ (UC-FOCUS-02 E1, E2). */
  function findUnavailable(run: Run, now: number): SignalType[] {
    const lost = (seenAt: number): boolean => now - seenAt > SIGNAL_LOST_MS
    return (run.opened?.policy.enabledSignals ?? []).filter(
      (signal) =>
        (CAMERA_SIGNALS.includes(signal) && run.cameraProblem !== null) ||
        (signal === S1 && lost(run.foregroundSeenAt)) ||
        (signal === S4 && lost(run.idleSeenAt)),
    )
  }

  function refreshUnavailable(run: Run, now: number): void {
    if (!run.opened) return
    const problem = run.camera.problem()
    const problemChanged = problem !== run.cameraProblem
    run.cameraProblem = problem
    const next = findUnavailable(run, now)
    const listChanged = next.join() !== run.unavailable.join()
    if (listChanged) {
      run.unavailable = next
      handle(run, run.opened.engine.setUnavailable(next, now))
    }
    if (listChanged || problemChanged) publish(run)
  }

  /** Ô "Camera của bạn": đổi hình, đổi nhãn ngay ở nhịp này, không chờ tới ngưỡng cảnh báo. */
  function refreshCamera(run: Run, seen: CameraSample | null): void {
    const stream = run.camera.stream()
    const fresh = seen && Date.now() - seen.at <= SLEEP_GAP_MS
    const attention: CameraAttention = fresh ? (cameraSignal(seen) ?? 'looking') : 'unknown'
    if (stream === run.cameraStream && attention === run.attention) return
    run.cameraStream = stream
    run.attention = attention
    publish(run)
  }

  async function reportUnavailable(run: Run): Promise<void> {
    const list = run.unavailable
    if (!run.opened || run.reporting || list.join() === run.reported || Date.now() < run.reportAt) return
    run.reporting = true
    try {
      await deps.api.updateSignals(run.opened.sessionId, list)
      run.reported = list.join()
    } catch {
      run.reportAt = Date.now() + RESEND_MS
    } finally {
      run.reporting = false
    }
  }

  // Phiên giám sát trên server

  async function open(run: Run): Promise<void> {
    const { unavailable } = run
    const bundle = await deps.api.openSession(
      { meetingId: run.meetingId, clientStartedAt: iso(serverNow(run)), unavailableSignals: unavailable },
      (info) => {
        // Chỉ lấy độ lệch một lần: đổi giữa chừng thì bộ đếm thấy đồng hồ nhảy.
        if (!run.opened) run.clockOffset = clockOffsetFrom(info)
      },
    )
    if (current !== run) return
    const { session: opened, policy, catalogVersion } = bundle
    run.attempts = 0
    run.error = null
    run.reported = unavailable.join()
    const serverPaused = opened.status === 'SELF_PAUSED'
    if (run.opened?.sessionId !== opened.sessionId) {
      run.opened = {
        sessionId: opened.sessionId,
        policy,
        catalogVersion,
        engine: createFocusEngine(policy, () => crypto.randomUUID()),
      }
      run.opened.engine.setUnavailable(unavailable, serverNow(run))
      // Mở lại app trong lúc đang tự tạm dừng: giữ nguyên lựa chọn đó.
      run.selfPaused = serverPaused
    } else if (!run.changes.length && run.selfPaused !== serverPaused) {
      // Phiên bị đóng rồi mở lại trong lúc mất mạng: lựa chọn trên máy là của người dùng, báo lại server.
      run.changes.push({ action: run.selfPaused ? 'pause' : 'resume', at: serverNow(run) })
    }
    void sendChanges(run)
    void startReading(run)
  }

  async function apply(run: Run, meeting: MonitoredMeeting): Promise<void> {
    if (!canMonitor(meeting)) return finish(run)
    run.startedAt = meeting.startedAt ? Date.parse(meeting.startedAt) : null
    run.waiting = meeting.status === 'SCHEDULED'
    if (meeting.status === 'PAUSED') {
      if (!run.meetingPaused) pauseWithMeeting(run, serverNow(run))
    } else {
      run.meetingPaused = false
    }
    publish(run)
    if (meeting.status !== 'LIVE') return
    await open(run)
    publish(run)
  }

  function pauseWithMeeting(run: Run, at: number): void {
    run.meetingPaused = true
    halt(run, at)
    publish(run)
  }

  /** Lấy lại trạng thái cuộc họp rồi mở phiên nếu cần. `first`: cuộc họp SCR-11 vừa tải, khỏi tải lại. */
  async function sync(run: Run, first?: MonitoredMeeting): Promise<void> {
    if (run.syncing) {
      run.syncAgain = true
      return
    }
    run.syncing = true
    run.syncAt = null
    try {
      let known = first
      do {
        run.syncAgain = false
        const meeting = known ?? (await deps.api.meeting(run.meetingId))
        known = undefined
        if (current !== run) return
        await apply(run, meeting)
      } while (run.syncAgain && current === run)
    } catch (error) {
      if (current !== run) return
      if (isDenied(error)) {
        finish(run)
        return
      }
      const delay = RETRY_DELAYS_MS[Math.min(run.attempts, RETRY_DELAYS_MS.length - 1)] ?? TICK_MS
      run.attempts += 1
      run.syncAt = Date.now() + delay
      const starting = error instanceof ApiError && error.code === 'INVALID_STATE' && run.attempts <= QUIET_ATTEMPTS
      run.error = starting ? null : error instanceof Error ? error.message : 'Chưa mở được giám sát tập trung.'
      publish(run)
    } finally {
      run.syncing = false
    }
  }

  /** Báo tạm dừng, tiếp tục theo đúng thứ tự đã bấm. Lỗi mạng thì nhịp sau gửi lại với mốc cũ. */
  function sendChanges(run: Run): Promise<void> {
    if (!run.opened || !run.changes.length || Date.now() < run.changeAt) return run.changing ?? Promise.resolve()
    const { sessionId } = run.opened
    const send = async (): Promise<void> => {
      await Promise.resolve()
      try {
        for (let change = run.changes[0]; change; change = run.changes[0]) {
          await deps.api.changeSession(sessionId, change.action, iso(change.at))
          run.changes.shift()
        }
      } catch (error) {
        if (error instanceof ApiError && error.status >= 400 && error.status < 500) {
          // Phiên trên server không còn ở trạng thái đó, ví dụ đã bị đóng vì mất heartbeat: mở lại rồi so trạng thái.
          run.changes = []
          run.syncAt = Date.now() + (RETRY_DELAYS_MS[0] ?? TICK_MS)
        } else {
          run.changeAt = Date.now() + RESEND_MS
        }
      } finally {
        run.changing = null
      }
    }
    run.changing ??= send()
    return run.changing
  }

  // Vòng đời

  function subscribe(run: Run): void {
    run.unsubscribe = deps.realtime.subscribe(
      meetingStateTopic(run.meetingId),
      (payload) => {
        const message = parseMeetingState(payload, run.meetingId)
        if (!message || current !== run) return
        const { kind, status, userId, offsetMs } = message
        if (kind === 'PARTICIPANT_LEFT' && userId === deps.userId()) return finish(run)
        if (kind === 'POLICY_UPDATED') return void sync(run)
        if (kind !== 'STATUS_CHANGED') return
        if (status === 'ENDED' || status === 'CANCELLED') return finish(run)
        if (status === 'PAUSED') {
          const now = serverNow(run)
          const pausedAt = run.startedAt !== null && offsetMs != null ? run.startedAt + offsetMs : now
          return pauseWithMeeting(run, Math.min(now, pausedAt))
        }
        void sync(run)
      },
      {
        onResync: () => {
          if (current !== run) return
          void sync(run)
          void deps.outbox.flush()
        },
        onError: () => {
          // Kết nối bỏ mọi topic cuộc họp khi một topic bị từ chối: hỏi REST, còn quyền thì đăng ký lại.
          run.unsubscribe = null
          run.subscribeAt = Date.now() + SIGNAL_LOST_MS
          if (current === run) void sync(run)
        },
      },
    )
  }

  function tick(run: Run): void {
    const local = Date.now()
    const now = serverNow(run)
    const slept = now - run.lastTickAt > SLEEP_GAP_MS
    run.lastTickAt = now
    if (run.syncAt !== null && local >= run.syncAt) void sync(run)
    if (!run.unsubscribe && local >= run.subscribeAt) subscribe(run)
    void sendChanges(run)
    if (!run.opened || run.selfPaused || run.meetingPaused) return
    if (!run.stopInputs && local >= run.readAt) void startReading(run)
    if (slept) {
      run.foregroundSeenAt = now
      run.idleSeenAt = now
    }
    const micInUse = followMic(run)
    run.camera.tick()
    refreshUnavailable(run, now)
    const seen = run.camera.sample()
    refreshCamera(run, seen)
    // Đang cho mọi người xem màn hình thì mở ứng dụng nào cũng là một phần cuộc họp (BR-FOCUS-06).
    const { foreground } = run
    const shown = foreground?.kind === 'RESTRICTED' && deps.sharingScreen()
    handle(
      run,
      run.opened.engine.tick(now, {
        foreground: shown ? { ...foreground, kind: 'MEETING' } : foreground,
        idle: run.idle,
        vision: seen && { ...seen, at: seen.at + run.clockOffset },
        lastSpeechAt: run.lastSpeechAt,
        micInUse,
      }),
    )
    deps.outbox.keepAlive(now)
    void reportUnavailable(run)
  }

  function leave(run: Run): void {
    if (timer) clearInterval(timer)
    timer = null
    halt(run, serverNow(run))
    run.unsubscribe?.()
    current = null
    state.set(OFF)
  }

  /** Rời phòng, cuộc họp kết thúc (UC-FOCUS-02 A3): gửi nốt mốc kết thúc các cảnh báo rồi đóng phiên. */
  function finish(run: Run): void {
    if (current !== run) return
    const closedAt = serverNow(run)
    leave(run)
    if (!run.opened) return
    const { sessionId } = run.opened
    deps.outbox.closeSession(sessionId)
    const close = async (): Promise<void> => {
      await sendChanges(run)
      await deps.outbox.flush()
      // Vừa vào lại phòng: phiên này đang chạy tiếp.
      if (current?.meetingId === run.meetingId) return
      // Không đóng được thì thôi: focus-service tự đóng khi nhận participant.left hoặc meeting.ended.
      await deps.api.changeSession(sessionId, 'close', iso(closedAt)).catch(() => undefined)
    }
    void close()
  }

  return {
    state,

    enter(meeting) {
      if (current?.meetingId === meeting.meetingId || !canMonitor(meeting)) return
      if (current) finish(current)
      const now = Date.now()
      const run: Run = {
        meetingId: meeting.meetingId,
        startedAt: null,
        clockOffset: 0,
        opened: null,
        waiting: false,
        meetingPaused: false,
        selfPaused: false,
        error: null,
        syncing: false,
        syncAgain: false,
        attempts: 0,
        syncAt: null,
        subscribeAt: 0,
        readAt: 0,
        reportAt: 0,
        changeAt: 0,
        unsubscribe: null,
        stopInputs: null,
        foreground: null,
        idle: null,
        foregroundSeenAt: now,
        idleSeenAt: now,
        lastSpeechAt: null,
        lastTickAt: now,
        camera: deps.createCamera(),
        cameraProblem: null,
        cameraStream: null,
        attention: 'unknown',
        unavailable: [],
        reported: '',
        reporting: false,
        changes: [],
        changing: null,
      }
      current = run
      subscribe(run)
      timer = setInterval(() => tick(run), TICK_MS)
      void sync(run, meeting)
    },

    async pause() {
      const run = current
      if (!run?.opened || run.selfPaused) return
      const at = serverNow(run)
      run.selfPaused = true
      halt(run, at)
      run.changes.push({ action: 'pause', at })
      run.changeAt = 0
      publish(run)
      await sendChanges(run)
    },

    async resume() {
      const run = current
      if (!run?.opened || !run.selfPaused) return
      run.selfPaused = false
      run.changes.push({ action: 'resume', at: serverNow(run) })
      run.changeAt = 0
      publish(run)
      void startReading(run)
      await sendChanges(run)
    },

    retry() {
      if (!current) return
      current.attempts = 0
      current.error = null
      publish(current)
      void sync(current)
    },

    async retryCamera() {
      await current?.camera.retry()
    },

    confirmListening() {
      if (current?.opened) handle(current, current.opened.engine.confirmListening(serverNow(current)))
    },

    signedOut() {
      if (current) leave(current)
      deps.outbox.suspend()
    },
  }
}

const savedListeners = new Set<(event: WarningSaved) => void>()

/** Server đã lưu cảnh báo của tôi hoặc mốc kết thúc của nó: báo người dùng, tải lại danh sách. Trả hàm hủy. */
export function onWarningSaved(listener: (event: WarningSaved) => void): () => void {
  savedListeners.add(listener)
  return () => {
    savedListeners.delete(listener)
  }
}

const outbox = createWarningOutbox({
  raise: focusApi.raiseWarning,
  end: focusApi.endWarning,
  onSaved: (event) => savedListeners.forEach((listener) => listener(event)),
})

/** Bộ giám sát dùng chung của app. */
export const focusMonitor = createFocusMonitor({
  api: focusApi,
  outbox,
  realtime,
  bridge: focusBridge,
  audioSession: activeAudioSession,
  createCamera: () => createCameraWatch((handlers) => openCamera(handlers, call.state.get().status !== 'off')),
  sharingScreen: () => call.state.get().sharing,
  userId: () => session.get().user?.userId ?? null,
})

let bound = false

/** Gọi một lần ở main.tsx: đăng nhập thì gửi nốt cảnh báo lần trước, đăng xuất thì ngừng. */
export function bindFocusToSession(): void {
  if (bound) return
  bound = true
  const apply = (): void => {
    const { status, user } = session.get()
    if (status === 'authenticated') outbox.open(user.userId)
    else if (status === 'anonymous') focusMonitor.signedOut()
  }
  session.subscribe(apply)
  apply()
}
