import { Link, useLocation } from 'react-router'
import { currentRoom } from '@/lib/meeting/room'
import { useStore } from '@/lib/store'

/** Nhắc đang trong phòng họp khi người dùng mở màn hình khác. Ngoài màn hình phòng họp thì mic MeetMate không thu. */
export function RoomIndicator() {
  const room = useStore(currentRoom)
  const { pathname } = useLocation()
  const path = room ? `/meetings/${encodeURIComponent(room.meetingId)}/live` : null
  if (!room || !path || pathname === path) return null
  return (
    <Link to={path} className="mr-auto flex min-w-0 items-center gap-2.5 rounded-md bg-live/10 px-3 py-1.5 text-sm text-live hover:bg-live/15">
      <span aria-hidden className="size-2 shrink-0 rounded-full bg-live" />
      <span className="truncate">Đang trong phòng <strong className="font-semibold">{room.title}</strong></span>
      <span className="shrink-0 font-semibold underline underline-offset-2">{room.live ? 'Quay lại để thu mic' : 'Quay lại phòng'}</span>
    </Link>
  )
}
