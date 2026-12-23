import { Mic, MicOff, Video, VideoOff } from 'lucide-react'
import { Avatar } from '@/components/features/shell/avatar'
import type { MeetingParticipant } from '@/lib/api/meetings'

const ORDER = { JOINED: 0, INVITED: 1, LEFT: 2, REMOVED: 3 } as const
const PRESENCE = { JOINED: 'Trong phòng', INVITED: 'Chưa vào', LEFT: 'Đã rời', REMOVED: '' } as const

/**
 * Người của cuộc họp. `live` thì hiện ai đang trong phòng, mic và (khi có gọi video hoặc giám sát bằng camera, `camera`) camera của
 * MeetMate trên máy họ đang bật hay tắt. Máy không được gửi audio theo chế độ thu âm thì không có biểu tượng mic.
 */
export function PeopleList({ people, live = false, camera = false }: { people: MeetingParticipant[]; live?: boolean; camera?: boolean }) {
  const shown = people.filter((person) => person.status !== 'REMOVED')
    .sort((a, b) => (live ? ORDER[a.status] - ORDER[b.status] : 0) || Number(b.role === 'HOST') - Number(a.role === 'HOST'))
  return (
    <ul className="space-y-2.5">
      {shown.map((person) => (
        <li key={person.userId} className="flex items-center gap-2.5 text-sm">
          <Avatar name={person.displayName} url={person.avatarUrl} className={live && person.status !== 'JOINED' ? 'opacity-50' : ''} />
          <span className="min-w-0 flex-1">
            <span className="block truncate">{person.displayName}</span>
            {(person.role === 'HOST' || live) && <span className="block text-xs text-muted-foreground">
              {person.role === 'HOST' && 'Chủ trì'}{person.role === 'HOST' && live && ', '}{live && (person.role === 'HOST' ? PRESENCE[person.status].toLowerCase() : PRESENCE[person.status])}
            </span>}
          </span>
          {live && person.status === 'JOINED' && <span className="flex shrink-0 items-center gap-2">
            {person.sendsAudio && (person.micOn
              ? <Mic className="size-4 text-success" role="img" aria-label="Đang bật mic MeetMate" />
              : <MicOff className="size-4 text-muted-foreground" role="img" aria-label="Đang tắt mic MeetMate" />)}
            {camera && (person.cameraOn
              ? <Video className="size-4 text-success" role="img" aria-label="Đang bật camera MeetMate" />
              : <VideoOff className="size-4 text-muted-foreground" role="img" aria-label="Đang tắt camera MeetMate" />)}
          </span>}
        </li>
      ))}
    </ul>
  )
}
