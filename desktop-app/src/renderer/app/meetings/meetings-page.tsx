import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { cn } from 'cn'
import { CalendarDays, CalendarPlus, Search } from 'lucide-react'
import { useState } from 'react'
import { Link, useSearchParams } from 'react-router'
import { MeetingCalendar } from '@/components/features/meeting/meeting-calendar'
import { MeetingList } from '@/components/features/meeting/meeting-list'
import { PageHeader } from '@/components/features/shell/page-header'
import { EmptyState, LoadError, Pager } from '@/components/features/shell/states'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Select } from '@/components/ui/select'
import { Skeleton } from '@/components/ui/skeleton'
import { Tabs, TabsList, TabsTrigger } from '@/components/ui/tabs'
import { useDebounced } from '@/hooks/use-debounced'
import { meetingKeys, meetingsApi, type MeetingFilter } from '@/lib/api/meetings'
import { teamsApi } from '@/lib/api/teams'
import { MEETING_TABS, type MeetingTab } from '@/lib/meeting/tabs'

type View = 'list' | 'week' | 'month'
const VIEWS: { value: View; label: string }[] = [
  { value: 'list', label: 'Danh sách' }, { value: 'week', label: 'Tuần' }, { value: 'month', label: 'Tháng' },
]

/** SCR-08 Cuộc họp của tôi: danh sách theo trạng thái, hoặc lịch tuần, tháng (UC-MEET-03). */
export function MeetingsPage() {
  const [params, setParams] = useSearchParams()
  const tab = (Object.keys(MEETING_TABS) as MeetingTab[]).find((key) => key === params.get('tab')) ?? 'all'
  const view = VIEWS.find(({ value }) => value === params.get('view'))?.value ?? 'list'
  const teamId = params.get('team') ?? ''
  const [text, setText] = useState('')
  const q = useDebounced(text.trim(), 300)
  const teams = useQuery({ queryKey: ['teams', 'mine'], queryFn: teamsApi.list })

  function change(values: Record<string, string>) {
    setParams((current) => {
      const next = new URLSearchParams(current)
      for (const [key, value] of Object.entries(values)) {
        if (value) next.set(key, value)
        else next.delete(key)
      }
      return next
    }, { replace: true })
  }

  return (
    <section className="space-y-6">
      <PageHeader title="Cuộc họp" description="Các cuộc họp bạn được mời ở mọi nhóm."
        actions={<Button asChild><Link to={'/meetings/new' + (teamId ? '?team=' + encodeURIComponent(teamId) : '')}>
          <CalendarPlus aria-hidden />Tạo cuộc họp</Link></Button>} />
      <div className="flex flex-wrap items-center gap-3">
        <div role="group" aria-label="Cách xem" className="inline-flex rounded-md border border-input bg-card p-0.5">
          {VIEWS.map((item) => (
            <button key={item.value} type="button" aria-pressed={view === item.value}
              onClick={() => change({ view: item.value === 'list' ? '' : item.value })}
              className={cn('rounded-[5px] px-3 py-1.5 text-sm outline-none focus-visible:ring-[3px] focus-visible:ring-ring/50',
                view === item.value ? 'bg-primary font-medium text-primary-foreground' : 'text-muted-foreground hover:text-foreground')}>
              {item.label}
            </button>
          ))}
        </div>
        <Select aria-label="Lọc theo nhóm" className="w-52" value={teamId} onChange={(event) => change({ team: event.target.value })}>
          <option value="">Tất cả nhóm</option>
          {teams.data?.map((team) => <option key={team.teamId} value={team.teamId}>{team.name}</option>)}
        </Select>
        <div className="relative min-w-52 flex-1">
          <Search className="pointer-events-none absolute top-1/2 left-3 size-4 -translate-y-1/2 text-muted-foreground" aria-hidden />
          <Input type="search" aria-label="Tìm theo tiêu đề" placeholder="Tìm theo tiêu đề" maxLength={100} className="pl-9"
            value={text} onChange={(event) => setText(event.target.value)} />
        </div>
      </div>
      {view === 'list' ? (
        <>
          <Tabs value={tab} onValueChange={(value) => change({ tab: value === 'all' ? '' : value })}>
            <TabsList aria-label="Trạng thái cuộc họp">
              {(Object.keys(MEETING_TABS) as MeetingTab[]).map((key) =>
                <TabsTrigger key={key} value={key} className="px-3">{MEETING_TABS[key].label}</TabsTrigger>)}
            </TabsList>
          </Tabs>
          <MeetingsOfTab key={tab + teamId + q} tab={tab} teamId={teamId || undefined} q={q || undefined} />
        </>
      ) : <MeetingCalendar view={view} teamId={teamId || undefined} q={q || undefined} />}
    </section>
  )
}

function MeetingsOfTab({ tab, teamId, q }: { tab: MeetingTab; teamId?: string; q?: string }) {
  const [page, setPage] = useState(0)
  const { status, sort, empty } = MEETING_TABS[tab]
  const filter: MeetingFilter = { teamId, q, status, sort, page, size: 20 }
  const meetings = useQuery({
    queryKey: meetingKeys.list('mine', filter),
    queryFn: ({ signal }) => meetingsApi.mine(filter, signal),
    placeholderData: keepPreviousData,
  })
  if (meetings.isPending) return <Skeleton className="h-48" aria-label="Đang tải cuộc họp" />
  if (meetings.isError) return <LoadError error={meetings.error} onRetry={() => void meetings.refetch()} />
  if (meetings.data.content.length === 0) {
    return <EmptyState icon={CalendarDays} title={q ? 'Không có cuộc họp khớp từ khóa' : empty}>
      {!q && (tab === 'all' || tab === 'upcoming') && <p>Bấm "Tạo cuộc họp" để lên lịch hoặc họp ngay với nhóm của bạn.</p>}
    </EmptyState>
  }
  return <div className="space-y-4">
    <MeetingList meetings={meetings.data.content} />
    <Pager page={page} totalPages={meetings.data.page.totalPages} onChange={setPage} />
  </div>
}
