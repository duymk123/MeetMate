import { Mic, MicOff } from 'lucide-react'
import { useEffect, useRef, useState } from 'react'
import { activeAudioSession } from '@/audio/session'
import { SendingLevel } from '@/components/features/meeting/sending-level'
import { Button } from '@/components/ui/button'
import { createLiveMic, MIC_IDLE, type LiveMic } from '@/lib/live/microphone'
import { setRoomMic } from '@/lib/meeting/room'
import { createStore, useStore } from '@/lib/store'

/**
 * Nút mic của cuộc họp ngoài MeetMate: mic chỉ thu khi đang ở SCR-11. Họp trong MeetMate dùng nút mic của cuộc gọi.
 * `autoStart`: người dùng đã vào phòng và cuộc họp LIVE thì bật mic luôn (UC-MEET-05 bước 5, UC-MEET-06 bước 6).
 */
export function LiveMicrophone({ meetingId, userId, autoStart = false }: { meetingId: string; userId: string; autoStart?: boolean }) {
  const [store] = useState(() => createStore({ ...MIC_IDLE, sending: activeAudioSession()?.meetingId === meetingId }))
  const { sending, muted, paused, busy, notice } = useStore(store)
  const mic = useRef<LiveMic | null>(null)

  useEffect(() => {
    const created = createLiveMic({ meetingId, userId, state: store })
    mic.current = created
    return () => created.dispose()
  }, [meetingId, store, userId])

  useEffect(() => {
    if (autoStart) mic.current?.start()
  }, [autoStart, meetingId, userId])

  // Người trong phòng thấy mic MeetMate của tôi bật hay tắt (UC-MEET-05 A6). Rời màn hình thì mic đã dừng.
  const live = sending && !muted
  useEffect(() => {
    setRoomMic(meetingId, live)
    return () => setRoomMic(meetingId, false)
  }, [live, meetingId])

  function toggle() {
    const session = activeAudioSession()
    if (!session) return mic.current?.start()
    if (session.meetingId !== meetingId) return store.set({ ...store.get(), notice: 'Một phòng khác đang dùng micro.' })
    mic.current?.setMuted(!muted)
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
