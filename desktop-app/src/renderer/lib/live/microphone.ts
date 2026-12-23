import { CaptureError } from '@/audio/capture'
import { clockOffsetFrom } from '@/audio/clock'
import { getPreferredMic } from '@/audio/devices'
import { activeAudioSession, startAudioSession, subscribeAudioSession, type LiveCaptureMode } from '@/audio/session'
import { api } from '@/lib/api/client'
import { realtime } from '@/lib/realtime/connection'
import type { Store } from '@/lib/store'

// Mic gửi tới phiên âm của một phòng họp (UC-MEET-05 bước 5, A5; UC-MEET-06 bước 6; UC-MEET-07). Chỉ dùng quyền đã được
// cấp khi vào phòng, không tự join hay đồng ý thay người dùng. Họp ngoài: SCR-11 tạo lúc mở, hủy lúc rời màn hình.
// Họp trong MeetMate: lib/meeting/room.ts giữ suốt lúc ở trong phòng (`keepAlive`), nên mở màn hình khác vẫn ghi.

type Detail = {
  meetingId: string
  status: string
  startedAt: string | null
  captureMode: LiveCaptureMode | 'IMPORT'
  myStatus: string
  consentRequired: boolean
  invitees?: { userId: string; status: string; sendsAudio?: boolean }[]
}

export type LiveMicState = { sending: boolean; muted: boolean; paused: boolean; busy: boolean; notice: string }
export const MIC_IDLE: LiveMicState = { sending: false, muted: false, paused: false, busy: false, notice: '' }

const RETRY_MS = 5_000

export interface LiveMicOptions {
  meetingId: string
  userId: string
  state: Store<LiveMicState>
  /** Tự ghi khi cuộc họp chạy, giữ lựa chọn tắt mic qua các lần dừng ghi, tự thử lại khi mất mạng. */
  keepAlive?: boolean
}

export interface LiveMic {
  start(): void
  setMuted(muted: boolean): void
  dispose(): void
}

export function createLiveMic({ meetingId, userId, state, keepAlive = false }: LiveMicOptions): LiveMic {
  const path = '/meetings/' + encodeURIComponent(meetingId)
  let current = activeAudioSession()
  if (current?.meetingId !== meetingId) current = null
  let pending: AbortController | undefined
  let resync: AbortController | undefined
  let retryTimer: ReturnType<typeof setTimeout> | undefined
  let disposed = false

  const patch = (changes: Partial<LiveMicState>): void => state.set({ ...state.get(), ...changes })
  const released = (): Partial<LiveMicState> => (keepAlive ? { sending: false } : { sending: false, muted: false })

  function allowed(detail: Detail): boolean {
    const me = detail.invitees?.find((person) => person.userId === userId)
    return detail.meetingId === meetingId && detail.myStatus === 'JOINED' && me?.status === 'JOINED'
      && me.sendsAudio === true && detail.consentRequired === false
      && ['PER_DEVICE', 'HOST_LOOPBACK', 'ROOM'].includes(detail.captureMode)
  }

  function stop(): void {
    pending?.abort()
    resync?.abort()
    clearTimeout(retryTimer)
    const session = activeAudioSession()
    if (session?.meetingId === meetingId) void session.stop()
    current = null
    patch({ ...released(), busy: false })
  }

  function retryLater(): void {
    clearTimeout(retryTimer)
    retryTimer = setTimeout(() => void enable(true), RETRY_MS)
  }

  /** `quiet`: app tự bật, chưa được phép ghi (chưa bắt đầu, đang tạm dừng) thì không báo gì. */
  async function enable(quiet: boolean): Promise<void> {
    if (pending || current || disposed) return
    const request = new AbortController()
    pending = request
    patch({ busy: true, notice: '' })
    let clockOffsetMs = 0
    try {
      const detail = await api<Detail>(path, {
        signal: request.signal,
        onResponse: (info) => { clockOffsetMs = clockOffsetFrom(info) },
      })
      if (request.signal.aborted) return
      if (!allowed(detail) || detail.status !== 'LIVE'
        || !detail.startedAt || detail.captureMode === 'IMPORT' || activeAudioSession()) {
        if (!quiet) patch({ notice: 'Chưa thể gửi âm thanh. Hãy kiểm tra trạng thái phòng, điều khoản và quyền gửi audio.' })
        return
      }
      const { muted } = state.get()
      const session = await startAudioSession({
        meetingId, clockOffsetMs, startedAt: detail.startedAt, captureMode: detail.captureMode,
        deviceId: getPreferredMic(), muted,
      })
      if (request.signal.aborted || session !== activeAudioSession()) {
        await session.stop()
        return
      }
      current = session
      // Bấm nút mic trong lúc đang mở.
      if (state.get().muted !== muted) session.setMuted(state.get().muted)
      patch({ sending: true, paused: false })
    } catch (error) {
      if (request.signal.aborted) return
      if (keepAlive && !(error instanceof CaptureError)) {
        patch({ notice: 'Chưa ghi được giọng của bạn. MeetMate đang tự thử lại.' })
        retryLater()
      } else patch({ notice: 'Không thể bật thu âm. Kiểm tra kết nối và quyền micro trên Windows.' })
    } finally {
      if (pending === request) pending = undefined
      if (!disposed) patch({ busy: pending !== undefined })
    }
  }

  async function checkAfterReconnect(): Promise<void> {
    if (!current) {
      if (keepAlive) void enable(true)
      return
    }
    resync?.abort()
    const request = new AbortController()
    resync = request
    let failed = false
    try {
      const detail = await api<Detail>(path, { signal: request.signal })
      if (request.signal.aborted) return
      if (allowed(detail) && detail.status === 'LIVE') {
        current?.resume()
        patch({ paused: false, notice: '' })
        return
      }
    } catch {
      if (request.signal.aborted) return
      failed = true
    }
    stop()
    patch({ notice: 'Đã dừng thu âm. Kiểm tra lại trạng thái phòng trước khi bật mic.' })
    if (keepAlive && failed) retryLater()
  }

  const offAudio = subscribeAudioSession(meetingId, (event) => {
    if (event.type === 'released') {
      current = null
      patch(released())
    }
    if (event.type === 'mic-ended' || event.type === 'stopped') {
      stop()
      patch({ notice: keepAlive ? 'Đã ngừng ghi giọng của bạn.' : 'Đã ngừng gửi âm thanh.' })
      // Rút tai nghe giữa chừng: chuyển sang mic còn lại.
      if (keepAlive && event.type === 'mic-ended') retryLater()
    }
  })
  const offState = realtime.subscribe('/topic/meetings/' + meetingId + '/state', (payload) => {
    if (!payload || typeof payload !== 'object') return
    const message = payload as Record<string, unknown>
    if (message.meetingId !== meetingId) return
    if (message.kind === 'POLICY_UPDATED' || (message.kind === 'PARTICIPANT_LEFT' && message.userId === userId)) stop()
    if (message.kind !== 'STATUS_CHANGED') return
    resync?.abort()
    if (message.status === 'PAUSED' && current && typeof message.offsetMs === 'number') {
      current.pause(message.offsetMs)
      patch({ paused: true, notice: keepAlive ? '' : 'Cuộc họp đang tạm dừng.' })
    } else if (message.status === 'LIVE') {
      current?.resume()
      patch({ paused: false, notice: '' })
      if (keepAlive) void enable(true)
    } else stop()
  }, { onError: stop, onResync: () => void checkAfterReconnect() })

  return {
    start: () => void enable(keepAlive),
    setMuted(muted) {
      if (current && current === activeAudioSession()) current.setMuted(muted)
      patch({ muted })
    },
    dispose() {
      disposed = true
      offAudio()
      offState()
      stop()
    },
  }
}
