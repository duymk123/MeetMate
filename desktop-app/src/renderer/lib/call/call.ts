import { getPreferredMic } from '@/audio/devices'
import { ApiError } from '@/lib/api/errors'
import { meetingsApi } from '@/lib/api/meetings'
import { captureBridge } from '@/lib/desktop'
import { createStore, type ReadableStore } from '@/lib/store'
import { openLiveKit } from './livekit'
import { CallRefusedError, type CallConnection, type CallEnd, type CallPerson, type CallTicket, type OpenCall } from './transport'

// Cuộc gọi video của phòng họp IN_APP (UC-MEET-05 A7, C18). Sống ở mức app: lib/meeting/room.ts gọi `join` lúc vào
// phòng, `leave` lúc ra, mở màn hình khác thì cuộc gọi vẫn chạy. Cuộc gọi lỗi không ảnh hưởng phòng họp, phiên âm.

const RETRY_DELAYS_MS = [2_000, 4_000, 8_000, 16_000, 30_000]
const MIC_RETRY_MS = 3_000

export type CallStatus = 'off' | 'connecting' | 'connected' | 'reconnecting' | 'failed'

export type CallState = {
  status: CallStatus
  meetingId: string | null
  /** Vì sao chưa gọi được. Có cả khi đang tự thử lại. */
  error: string | null
  /** `code` của server khi không cấp vé. */
  errorCode: string | null
  /** Cuộc gọi bị dừng từ phía LiveKit, không tự nối lại. */
  ended: Exclude<CallEnd, 'lost'> | null
  /** Nút mic, dùng chung với phiên âm. Bật khi vào phòng. */
  micOn: boolean
  /** Mic đang thật sự gửi tới người khác. */
  micSending: boolean
  cameraOn: boolean
  sharing: boolean
  /** Đang mở hoặc đóng camera, màn hình. */
  busy: boolean
  /** Lỗi mở mic, camera, màn hình. */
  notice: string | null
  people: readonly CallPerson[]
}

const OFF: CallState = {
  status: 'off',
  meetingId: null,
  error: null,
  errorCode: null,
  ended: null,
  micOn: true,
  micSending: false,
  cameraOn: false,
  sharing: false,
  busy: false,
  notice: null,
  people: [],
}

const ENDED_MESSAGES: Record<Exclude<CallEnd, 'lost'>, string> = {
  replaced: 'Bạn vừa vào cuộc gọi này ở máy khác, nên máy này đã ngừng gọi.',
  removed: 'Bạn đã được đưa ra khỏi cuộc gọi.',
  closed: 'Cuộc gọi đã được đóng.',
}

const OFFLINE = 'Chưa nối được cuộc gọi. MeetMate đang tự thử lại, phòng họp và phiên âm vẫn chạy.'
const REFUSED = 'Máy chủ gọi video không nhận yêu cầu, có thể đã hết hạn mức. Phòng họp và phiên âm vẫn chạy.'

function deviceMessage(error: unknown, device: 'micro' | 'camera'): string {
  const name = error instanceof DOMException ? error.name : ''
  if (name === 'NotAllowedError' || name === 'SecurityError') {
    return `Windows đang chặn ${device}. Mở Cài đặt, mục Quyền riêng tư, ${device === 'micro' ? 'Micrô' : 'Camera'} rồi bật lại.`
  }
  if (name === 'NotFoundError' || name === 'OverconstrainedError') return `Không tìm thấy ${device} trên máy này.`
  return `Không mở được ${device}. Có thể ứng dụng khác đang dùng.`
}

export interface CallDeps {
  ticket(meetingId: string): Promise<CallTicket>
  open: OpenCall
  /** Mở lượt chia sẻ màn hình ở main. Ném lỗi khi chạy ngoài Electron. */
  allowScreen(params: { meetingId: string; screenId: string }): Promise<void>
  micDevice(): string | null
}

export interface Call {
  state: ReadableStore<CallState>
  join(meetingId: string): void
  leave(): void
  /** Nút "Thử lại" khi cuộc gọi đã dừng. */
  retry(): void
  setMicOn(on: boolean): void
  setCamera(on: boolean): Promise<void>
  shareScreen(screenId: string): Promise<void>
  stopShare(): Promise<void>
}

type Run = {
  meetingId: string
  connection: CallConnection | null
  attempts: number
  timer: ReturnType<typeof setTimeout> | null
  /** Người dùng đã bật camera: nối lại thì bật lại. */
  wantsCamera: boolean
  micSyncing: boolean
  micAgain: boolean
}

export function createCall(deps: CallDeps): Call {
  const state = createStore<CallState>(OFF)
  let current: Run | null = null

  const patch = (run: Run, changes: Partial<CallState>): void => {
    if (current === run) state.set({ ...state.get(), ...changes })
  }

  function drop(run: Run): void {
    if (run.timer) clearTimeout(run.timer)
    run.timer = null
    run.connection?.close()
    run.connection = null
  }

  function fail(run: Run, changes: Partial<CallState>): void {
    drop(run)
    patch(run, { status: 'failed', people: [], micSending: false, cameraOn: false, sharing: false, busy: false, ...changes })
  }

  /** Không cấp vé vì trạng thái, điều khoản hoặc thiếu khóa: thử lại ngay cũng vậy, để người dùng bấm. */
  function isFinal(error: unknown): error is ApiError {
    return error instanceof ApiError
      && ([403, 404, 409, 410].includes(error.status) || error.code === 'CALL_SERVICE_UNAVAILABLE')
  }

  function onPeople(run: Run, people: CallPerson[]): void {
    const me = people.find((person) => person.self)
    const sharing = !!me?.screen
    // Rút màn hình hoặc Windows ngừng chia sẻ giữa chừng: nói để người dùng biết.
    const cut = state.get().sharing && !sharing && !state.get().busy
    patch(run, {
      people, micSending: !!me?.micOn, cameraOn: !!me?.camera, sharing, ...(cut && { notice: 'Đã dừng chia sẻ màn hình.' }),
    })
  }

  function onEnd(run: Run, reason: CallEnd): void {
    if (current !== run) return
    run.connection = null
    if (reason !== 'lost') return fail(run, { error: ENDED_MESSAGES[reason], errorCode: null, ended: reason })
    const wasSharing = state.get().sharing
    patch(run, {
      status: 'reconnecting', people: [], micSending: false, cameraOn: false, sharing: false, busy: false,
      ...(wasSharing && { notice: 'Đã dừng chia sẻ màn hình vì mất kết nối.' }),
    })
    void connect(run)
  }

  async function connect(run: Run): Promise<void> {
    try {
      const ticket = await deps.ticket(run.meetingId)
      if (current !== run) return
      const connection = await deps.open(ticket, {
        onPeople: (people) => onPeople(run, people),
        onInterrupted: (interrupted) => patch(run, { status: interrupted ? 'reconnecting' : 'connected' }),
        onEnd: (reason) => onEnd(run, reason),
      })
      if (current !== run) return connection.close()
      run.connection = connection
      run.attempts = 0
      patch(run, { status: 'connected', error: null, errorCode: null, ended: null })
      void syncMic(run)
      if (run.wantsCamera) void setCamera(true)
    } catch (error) {
      if (current !== run) return
      if (isFinal(error)) return fail(run, { error: error.message, errorCode: error.code, ended: null })
      if (error instanceof CallRefusedError) return fail(run, { error: REFUSED, errorCode: null, ended: null })
      const delay = RETRY_DELAYS_MS[Math.min(run.attempts, RETRY_DELAYS_MS.length - 1)]
      run.attempts += 1
      patch(run, { error: OFFLINE, errorCode: null })
      run.timer = setTimeout(() => void connect(run), delay)
    }
  }

  /** Đưa mic của cuộc gọi về đúng nút mic. Bấm liên tục thì làm lần lượt, lần cuối thắng. */
  async function syncMic(run: Run): Promise<void> {
    if (run.micSyncing) {
      run.micAgain = true
      return
    }
    run.micSyncing = true
    try {
      do {
        run.micAgain = false
        const { connection } = run
        const { micOn } = state.get()
        if (!connection || current !== run) return
        // Chưa từng bật thì tắt không cần làm gì, khỏi mở mic.
        if (!micOn && !state.get().micSending) continue
        try {
          await connection.setMic(micOn, deps.micDevice() ?? undefined)
        } catch (error) {
          if (run.connection !== connection || !micOn) continue
          if (error instanceof DOMException) patch(run, { micOn: false, notice: deviceMessage(error, 'micro') })
          else run.timer = setTimeout(() => void syncMic(run), MIC_RETRY_MS)
        }
      } while (run.micAgain)
    } finally {
      run.micSyncing = false
    }
  }

  async function setCamera(on: boolean): Promise<void> {
    const run = current
    if (!run) return
    run.wantsCamera = on
    const { connection } = run
    if (!connection) return
    patch(run, { busy: true, notice: null })
    try {
      await connection.setCamera(on)
    } catch (error) {
      if (run.connection === connection) {
        run.wantsCamera = false
        patch(run, { notice: deviceMessage(error, 'camera') })
      }
    } finally {
      patch(run, { busy: false })
    }
  }

  async function setScreen(on: boolean, screenId?: string): Promise<void> {
    const run = current
    const connection = run?.connection
    if (!run || !connection) return
    patch(run, { busy: true, notice: null })
    try {
      if (on && screenId) await deps.allowScreen({ meetingId: run.meetingId, screenId })
      await connection.setScreen(on)
    } catch {
      if (run.connection === connection && on) patch(run, { notice: 'Không chia sẻ được màn hình này. Hãy thử lại.' })
    } finally {
      patch(run, { busy: false })
    }
  }

  function start(meetingId: string, kept: Partial<CallState>): void {
    const run: Run = {
      meetingId, connection: null, attempts: 0, timer: null, wantsCamera: false, micSyncing: false, micAgain: false,
    }
    current = run
    state.set({ ...OFF, ...kept, status: 'connecting', meetingId })
    void connect(run)
  }

  function leave(): void {
    if (current) drop(current)
    current = null
    state.set(OFF)
  }

  return {
    state,
    join(meetingId) {
      if (current?.meetingId === meetingId) return
      leave()
      start(meetingId, {})
    },
    leave,
    retry() {
      const run = current
      if (!run || state.get().status !== 'failed') return
      drop(run)
      start(run.meetingId, { micOn: state.get().micOn })
    },
    setMicOn(on) {
      const run = current
      if (!run) return
      patch(run, { micOn: on, notice: null })
      void syncMic(run)
    },
    setCamera,
    shareScreen: (screenId) => setScreen(true, screenId),
    stopShare: () => setScreen(false),
  }
}

/** Cuộc gọi dùng chung của app. */
export const call = createCall({
  ticket: meetingsApi.callToken,
  open: openLiveKit,
  allowScreen: async (params) => {
    const bridge = captureBridge()
    if (!bridge) throw new Error('Chỉ chia sẻ màn hình được trong ứng dụng MeetMate trên máy tính.')
    await bridge.allowScreen(params)
  },
  micDevice: getPreferredMic,
})
