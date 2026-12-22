import { Badge } from '@/components/ui/badge'
import type { MeetingStatus } from '@/lib/api/meetings'
import { MEETING_STATUS_LABELS } from '@/lib/meeting/labels'

const variants = { SCHEDULED: 'info', LIVE: 'live', PAUSED: 'warning', ENDED: 'secondary', CANCELLED: 'outline' } as const

export function MeetingStatusBadge({ status }: { status: MeetingStatus }) {
  return (
    <Badge variant={variants[status]}>
      {status === 'LIVE' && <span aria-hidden className="size-1.5 animate-pulse rounded-full bg-live" />}
      {MEETING_STATUS_LABELS[status]}
    </Badge>
  )
}
