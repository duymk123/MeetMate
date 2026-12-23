import { Mic, MicOff, MonitorX } from 'lucide-react'
import { Link, useLocation } from 'react-router'
import { Button } from '@/components/ui/button'
import { call } from '@/lib/call/call'
import { currentRoom } from '@/lib/meeting/room'
import { useStore } from '@/lib/store'

/**
 * Nhắc đang trong phòng họp khi người dùng mở màn hình khác. Họp ngoài thì mic MeetMate chỉ thu ở màn hình phòng họp.
 * Họp trong MeetMate thì mọi người vẫn nghe mình, nên ở đây có nút mic và nút dừng chia sẻ màn hình (UC-MEET-05 A7).
 */
export function RoomIndicator() {
  const room = useStore(currentRoom)
  const { pathname } = useLocation()
  const path = room ? `/meetings/${encodeURIComponent(room.meetingId)}/live` : null
  if (!room || !path || pathname === path) return null
  return (
    <div className="mr-auto flex min-w-0 items-center gap-2">
      <Link to={path} className="flex min-w-0 items-center gap-2.5 rounded-md bg-live/10 px-3 py-1.5 text-sm text-live hover:bg-live/15">
        <span aria-hidden className="size-2 shrink-0 rounded-full bg-live" />
        <span className="truncate">Đang trong phòng <strong className="font-semibold">{room.title}</strong></span>
        <span className="shrink-0 font-semibold underline underline-offset-2">{room.live && !room.inApp ? 'Quay lại để thu mic' : 'Quay lại phòng'}</span>
      </Link>
      {room.inApp && <CallShortcuts />}
    </div>
  )
}

function CallShortcuts() {
  const { micOn, sharing } = useStore(call.state)
  return <>
    <Button size="sm" variant="outline" onClick={() => call.setMicOn(!micOn)}>
      {micOn ? <MicOff aria-hidden /> : <Mic aria-hidden />}{micOn ? 'Tắt mic' : 'Bật mic'}
    </Button>
    {sharing && <Button size="sm" variant="destructive" onClick={() => void call.stopShare()}><MonitorX aria-hidden />Dừng chia sẻ</Button>}
  </>
}
