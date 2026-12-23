import { Link, useLocation } from 'react-router'
import { MeetingStatusBadge } from '@/components/features/meeting/meeting-status-badge'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { useMeetingListUpdates } from '@/hooks/use-meeting'
import type { MeetingSummary } from '@/lib/api/meetings'
import { formatDay, formatTime } from '@/lib/format'
import { groupByDay, meetingTime } from '@/lib/meeting/calendar'
import { PROCESSING_LABELS } from '@/lib/meeting/labels'

const pathOf = (meeting: MeetingSummary) => '/meetings/' + encodeURIComponent(meeting.meetingId)

/** Danh sách cuộc họp gom theo ngày; cột lề là giờ bắt đầu theo múi giờ nhóm (UC-MEET-03 bước 2). */
export function MeetingList({ meetings, showTeam = true }: { meetings: MeetingSummary[]; showTeam?: boolean }) {
  useMeetingListUpdates(meetings.map((meeting) => meeting.meetingId))
  return (
    <div className="space-y-6">
      {groupByDay(meetings).map(({ key, meetings: items }) => {
        const at = items[0] && meetingTime(items[0])
        return (
          <section key={key} className="space-y-2">
            <h2 className="text-sm font-semibold">{at ? formatDay(at, items[0]?.timezone) : 'Chưa có giờ'}</h2>
            <ul className="sheet">
              {items.map((meeting) => <MeetingRow key={meeting.meetingId} meeting={meeting} showTeam={showTeam} />)}
            </ul>
          </section>
        )
      })}
    </div>
  )
}

function MeetingRow({ meeting, showTeam }: { meeting: MeetingSummary; showTeam: boolean }) {
  const at = meetingTime(meeting)
  const path = pathOf(meeting)
  const { pathname, search } = useLocation()
  // Từ biên bản quay lại đúng tab và bộ lọc đang xem.
  const fromList = { back: { to: pathname + search, label: 'Cuộc họp' } }
  // Không được mời thì chỉ mở được biên bản đã phát hành (V10).
  const minutesOnly = meeting.access === 'MINUTES_ONLY'
  const inRoom = meeting.status === 'LIVE' || meeting.status === 'PAUSED'
  return (
    <li className="sheet-row">
      <time dateTime={at ?? undefined} className="text-base! font-medium text-foreground!">
        {at ? formatTime(at, meeting.timezone) : '–'}
      </time>
      <div className="flex flex-wrap items-center gap-x-4 gap-y-3">
        <div className="min-w-0 flex-1 basis-72 space-y-1">
          <Link to={minutesOnly ? path + '/minutes' : path} state={minutesOnly ? fromList : undefined} className="font-semibold hover:text-primary hover:underline">
            {meeting.title}
          </Link>
          <p className="text-sm text-muted-foreground">
            {showTeam && <>{meeting.teamName}, </>}{showTeam ? 'chủ' : 'Chủ'} trì {meeting.host.displayName}
          </p>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <MeetingStatusBadge status={meeting.status} />
          {meeting.consentRequired && meeting.status !== 'ENDED' && meeting.status !== 'CANCELLED' &&
            <Badge variant="warning">Cần đồng ý điều khoản</Badge>}
          {meeting.status === 'ENDED' && !minutesOnly && meeting.processingStatus && meeting.processingStatus !== 'COMPLETED' &&
            <Badge variant={meeting.processingStatus === 'FAILED' ? 'live' : 'outline'}>{PROCESSING_LABELS[meeting.processingStatus]}</Badge>}
          {meeting.status === 'ENDED' && meeting.minutesStatus &&
            <Badge variant={meeting.minutesStatus === 'PUBLISHED' ? 'success' : 'warning'}>
              {meeting.minutesStatus === 'PUBLISHED' ? 'Biên bản đã phát hành' : 'Biên bản nháp'}
            </Badge>}
        </div>
        <div className="flex gap-2">
          {inRoom && <Button asChild size="sm"><Link to={path + '/lobby'}>Vào phòng</Link></Button>}
          {meeting.status === 'ENDED' && <Button asChild size="sm" variant="outline"><Link to={path + '/minutes'} state={fromList}>Biên bản</Link></Button>}
          {meeting.status === 'ENDED' && !minutesOnly && <Button asChild size="sm" variant="ghost"><Link to={path}>Phiên âm</Link></Button>}
        </div>
      </div>
    </li>
  )
}
