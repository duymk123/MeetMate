import { Mic, MicOff } from 'lucide-react'
import { useEffect, useRef, useState } from 'react'
import { clockOffsetFrom } from '@/audio/clock'
import { getPreferredMic } from '@/audio/devices'
import { activeAudioSession, startAudioSession, subscribeAudioSession, type LiveCaptureMode } from '@/audio/session'
import { MicLevelMeter } from '@/components/features/meeting/mic-level-meter'
import { Button } from '@/components/ui/button'
import { api } from '@/lib/api/client'
import { setRoomMic } from '@/lib/meeting/room'
import { realtime } from '@/lib/realtime/connection'
import { useStore, type ReadableStore } from '@/lib/store'

type Detail = {
  meetingId: string
  status: string
  startedAt: string | null
  captureMode: LiveCaptureMode | 'IMPORT'
  myStatus: string
  consentRequired: boolean
  invitees?: { userId: string; status: string; sendsAudio?: boolean }[]
}

// Trang trực tiếp chỉ dùng quyền đã được cấp khi vào phòng, không tự join hay đồng ý thay người dùng.
// `autoStart`: người dùng đã vào phòng và cuộc họp LIVE thì bật mic luôn (UC-MEET-05 bước 5, UC-MEET-06 bước 6).
export function LiveMicrophone({ meetingId, userId, autoStart = false }: { meetingId: string; userId: string; autoStart?: boolean }) {
  const [sending, setSending] = useState(() => activeAudioSession()?.meetingId === meetingId)
  const [muted, setMuted] = useState(false)
  const [paused, setPaused] = useState(false)
  const [busy, setBusy] = useState(false)
  const [notice, setNotice] = useState('')
  const start = useRef<() => void>(() => undefined)

  useEffect(() => {
    let current = activeAudioSession()
    if (current?.meetingId !== meetingId) current = null
    let pending: AbortController | undefined
    let resync: AbortController | undefined
    let disposed = false
    const path = '/meetings/' + encodeURIComponent(meetingId)
    function allowed(detail: Detail) {
      const me = detail.invitees?.find(person => person.userId === userId)
      return detail.meetingId === meetingId && detail.myStatus === 'JOINED' && me?.status === 'JOINED'
        && me.sendsAudio === true && detail.consentRequired === false
        && ['PER_DEVICE', 'HOST_LOOPBACK', 'ROOM'].includes(detail.captureMode)
    }
    function stop() {
      pending?.abort()
      resync?.abort()
      const session = activeAudioSession()
      if (session?.meetingId === meetingId) void session.stop()
      current = null
      setSending(false)
      setMuted(false)
      setBusy(false)
    }
    async function enable() {
      if (pending || current || disposed) return
      const request = new AbortController()
      pending = request
      setBusy(true)
      setNotice('')
      let clockOffsetMs = 0
      try {
        const detail = await api<Detail>(path, {
          signal: request.signal,
          onResponse: info => { clockOffsetMs = clockOffsetFrom(info) },
        })
        if (request.signal.aborted) return
        if (!allowed(detail) || detail.status !== 'LIVE'
          || !detail.startedAt || detail.captureMode === 'IMPORT' || activeAudioSession()) {
          setNotice('Chưa thể gửi âm thanh. Hãy kiểm tra trạng thái phòng, điều khoản và quyền gửi audio.')
          return
        }
        const session = await startAudioSession({
          meetingId, clockOffsetMs, startedAt: detail.startedAt, captureMode: detail.captureMode,
          deviceId: getPreferredMic(),
        })
        if (request.signal.aborted || session !== activeAudioSession()) {
          await session.stop()
          return
        }
        current = session
        setSending(true)
      } catch {
        if (!request.signal.aborted) setNotice('Không thể bật thu âm. Kiểm tra kết nối và quyền micro trên Windows.')
      } finally {
        if (pending === request) pending = undefined
        if (!disposed) setBusy(false)
      }
    }
    start.current = () => void enable()
    async function checkAfterReconnect() {
      if (!current) return
      resync?.abort()
      const request = new AbortController()
      resync = request
      try {
        const detail = await api<Detail>(path, { signal: request.signal })
        if (request.signal.aborted) return
        if (allowed(detail) && detail.status === 'LIVE') {
          current?.resume()
          setPaused(false)
          setNotice('')
          return
        }
      } catch {
        if (request.signal.aborted) return
      }
      stop()
      setNotice('Đã dừng thu âm. Kiểm tra lại trạng thái phòng trước khi bật mic.')
    }
    const offAudio = subscribeAudioSession(meetingId, event => {
      if (event.type === 'released') {
        current = null
        setSending(false)
        setMuted(false)
      }
      if (event.type === 'mic-ended' || event.type === 'stopped') {
        stop()
        setNotice('Đã ngừng gửi âm thanh.')
      }
    })
    const offState = realtime.subscribe('/topic/meetings/' + meetingId + '/state', payload => {
      if (!payload || typeof payload !== 'object') return
      const state = payload as Record<string, unknown>
      if (state.meetingId !== meetingId) return
      if (state.kind === 'POLICY_UPDATED' || (state.kind === 'PARTICIPANT_LEFT' && state.userId === userId)) stop()
      if (state.kind !== 'STATUS_CHANGED') return
      resync?.abort()
      if (state.status === 'PAUSED' && current && typeof state.offsetMs === 'number') {
        current.pause(state.offsetMs)
        setPaused(true)
        setNotice('Cuộc họp đang tạm dừng.')
      } else if (state.status === 'LIVE') {
        current?.resume()
        setPaused(false)
        setNotice('')
      } else stop()
    }, { onError: stop, onResync: () => void checkAfterReconnect() })
    return () => {
      disposed = true
      offAudio()
      offState()
      stop()
    }
  }, [meetingId, userId])

  useEffect(() => {
    if (autoStart) start.current()
  }, [autoStart, meetingId, userId])

  // Người trong phòng thấy mic MeetMate của tôi bật hay tắt (UC-MEET-05 A6). Rời màn hình thì mic đã dừng.
  const live = sending && !muted
  useEffect(() => {
    setRoomMic(meetingId, live)
    return () => setRoomMic(meetingId, false)
  }, [live, meetingId])

  function toggle() {
    const session = activeAudioSession()
    if (!session) return start.current()
    if (session.meetingId !== meetingId) return setNotice('Một phòng khác đang dùng micro.')
    session.setMuted(!muted)
    setMuted(!muted)
  }

  return <div className="space-y-2 rounded-lg border bg-card p-4">
    <div className="flex flex-wrap items-center gap-3">
    <Button variant={sending && !muted ? 'outline' : 'default'} disabled={busy} onClick={toggle}>
      {sending && !muted ? <MicOff aria-hidden /> : <Mic aria-hidden />}
      {busy ? 'Đang mở micro…' : sending && !muted ? 'Tắt mic MeetMate' : 'Bật mic MeetMate'}
    </Button>
    {sending && !muted && (paused ? <span className="text-sm text-muted-foreground">Tạm dừng ghi</span> : <SendingLevel />)}
    </div>
    <p className="text-sm text-muted-foreground">Nút này chỉ điều khiển âm thanh gửi đến MeetMate. Ở chế độ thu âm hệ thống, máy chủ trì gửi cả tiếng từ loa và micro.</p>
    {notice && <p role="status" className="text-sm font-medium">{notice}</p>}
  </div>
}

/** Mức âm lượng đang gửi, để người dùng biết mic có thu được giọng mình. */
function SendingLevel() {
  const level = activeAudioSession()?.level
  return level ? <LevelOf store={level} /> : null
}

function LevelOf({ store }: { store: ReadableStore<number> }) {
  return <span className="flex w-40 items-center gap-2 text-sm text-live">
    Đang ghi<MicLevelMeter level={useStore(store)} className="flex-1" />
  </span>
}
