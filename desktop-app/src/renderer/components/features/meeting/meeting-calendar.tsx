import { useQuery } from '@tanstack/react-query'
import { cn } from 'cn'
import { ChevronLeft, ChevronRight } from 'lucide-react'
import { useState } from 'react'
import { Link } from 'react-router'
import { LoadError } from '@/components/features/shell/states'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/skeleton'
import { useMeetingListUpdates } from '@/hooks/use-meeting'
import { meetingKeys, meetingsApi, type MeetingFilter, type MeetingSummary } from '@/lib/api/meetings'
import { formatShortDate, formatTime } from '@/lib/format'
import { calendarDays, dayKey, meetingTime, moveAnchor, type CalendarView } from '@/lib/meeting/calendar'

const WEEKDAYS = ['Thứ Hai', 'Thứ Ba', 'Thứ Tư', 'Thứ Năm', 'Thứ Sáu', 'Thứ Bảy', 'Chủ nhật']
const MAX_PAGES = 6

async function loadRange(filter: MeetingFilter, signal: AbortSignal): Promise<MeetingSummary[]> {
  const items: MeetingSummary[] = []
  for (let page = 0; page < MAX_PAGES; page++) {
    const result = await meetingsApi.mine({ ...filter, page, size: 50 }, signal)
    items.push(...result.content)
    if (page + 1 >= result.page.totalPages) break
  }
  return items
}

/** Dạng lịch tuần, tháng của SCR-08 (UC-MEET-03 A3). */
export function MeetingCalendar({ view, teamId, q }: { view: CalendarView; teamId?: string; q?: string }) {
  const [anchor, setAnchor] = useState(() => new Date())
  const days = calendarDays(anchor, view)
  const from = days[0]!
  const last = days[days.length - 1]!
  // Rộng thêm một ngày hai đầu: múi giờ nhóm có thể khác múi giờ của máy.
  const filter: MeetingFilter = {
    teamId, q,
    from: new Date(from.getFullYear(), from.getMonth(), from.getDate() - 1).toISOString(),
    to: new Date(last.getFullYear(), last.getMonth(), last.getDate() + 2).toISOString(),
  }
  const meetings = useQuery({
    queryKey: meetingKeys.list('calendar', filter),
    queryFn: ({ signal }) => loadRange(filter, signal),
  })
  useMeetingListUpdates((meetings.data ?? []).map((meeting) => meeting.meetingId))
  const byDay = new Map<string, MeetingSummary[]>()
  for (const meeting of meetings.data ?? []) {
    const at = meetingTime(meeting)
    if (!at) continue
    const key = dayKey(at, meeting.timezone)
    byDay.set(key, [...(byDay.get(key) ?? []), meeting])
  }
  const today = dayKey(new Date())
  const heading = view === 'month'
    ? `Tháng ${anchor.getMonth() + 1} năm ${anchor.getFullYear()}`
    : `${formatShortDate(from.toISOString())} đến ${last.toLocaleDateString('vi-VN')}`
  return (
    <section aria-label="Lịch họp" className="space-y-3">
      <div className="flex items-center gap-2">
        <h2 className="mr-auto text-lg font-semibold">{heading}</h2>
        <Button size="sm" variant="outline" onClick={() => setAnchor(new Date())}>Hôm nay</Button>
        <Button size="icon-sm" variant="outline" aria-label={view === 'month' ? 'Tháng trước' : 'Tuần trước'}
          onClick={() => setAnchor(moveAnchor(anchor, view, -1))}><ChevronLeft aria-hidden /></Button>
        <Button size="icon-sm" variant="outline" aria-label={view === 'month' ? 'Tháng sau' : 'Tuần sau'}
          onClick={() => setAnchor(moveAnchor(anchor, view, 1))}><ChevronRight aria-hidden /></Button>
      </div>
      {meetings.isError && <LoadError error={meetings.error} onRetry={() => void meetings.refetch()} />}
      {meetings.isPending ? <Skeleton className="h-96" aria-label="Đang tải lịch họp" /> : (
        <div className="overflow-hidden rounded-lg border bg-card">
          <div aria-hidden className="grid grid-cols-7 border-b text-center text-xs font-medium text-muted-foreground">
            {WEEKDAYS.map((name) => <span key={name} className="py-2">{name}</span>)}
          </div>
          <ol className="-mr-px -mb-px grid grid-cols-7">
            {days.map((day) => {
              const key = dayKey(day)
              const items = byDay.get(key) ?? []
              return (
                <li key={key} aria-label={day.toLocaleDateString('vi-VN', { weekday: 'long', day: 'numeric', month: 'long' })}
                  className={cn('space-y-1 border-r border-b p-1.5', view === 'month' ? 'min-h-26' : 'min-h-80',
                    view === 'month' && day.getMonth() !== anchor.getMonth() && 'bg-muted/60 text-muted-foreground')}>
                  <span className={cn('inline-flex size-6 items-center justify-center rounded-full text-xs tabular-nums',
                    key === today && 'bg-primary font-semibold text-primary-foreground')}>{day.getDate()}</span>
                  {items.map((meeting) => <CalendarItem key={meeting.meetingId} meeting={meeting} compact={view === 'month'} />)}
                </li>
              )
            })}
          </ol>
        </div>
      )}
    </section>
  )
}

function CalendarItem({ meeting, compact }: { meeting: MeetingSummary; compact: boolean }) {
  const at = meetingTime(meeting)
  const live = meeting.status === 'LIVE' || meeting.status === 'PAUSED'
  return (
    <Link
      to={'/meetings/' + encodeURIComponent(meeting.meetingId)}
      title={meeting.title}
      className={cn(
        'block rounded-md px-1.5 py-1 text-xs leading-snug hover:underline',
        live ? 'bg-live/10 text-live' : meeting.status === 'SCHEDULED' ? 'bg-primary/10 text-primary' : 'bg-muted text-muted-foreground',
        meeting.status === 'CANCELLED' && 'line-through',
        compact && 'truncate',
      )}
    >
      <span className="font-semibold tabular-nums">{at && formatTime(at, meeting.timezone)}</span> {meeting.title}
    </Link>
  )
}
