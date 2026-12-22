import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { CalendarDays } from 'lucide-react'
import { useState } from 'react'
import { MeetingList } from '@/components/features/meeting/meeting-list'
import { EmptyState, LoadError, Pager } from '@/components/features/shell/states'
import { Skeleton } from '@/components/ui/skeleton'
import { Tabs, TabsList, TabsTrigger } from '@/components/ui/tabs'
import { meetingKeys, meetingsApi, type MeetingFilter } from '@/lib/api/meetings'
import { MEETING_TABS, type MeetingTab } from '@/lib/meeting/tabs'

/** Cuộc họp của nhóm ở SCR-06 (UC-MEET-03 A2, A6): "Tất cả" và "Đã kết thúc" có cả biên bản đã phát hành của cuộc họp tôi không dự. */
export function TeamMeetings({ teamId }: { teamId: string }) {
  const [tab, setTab] = useState<MeetingTab>('all')
  const [page, setPage] = useState(0)
  const { status, sort, empty } = MEETING_TABS[tab]
  const filter: MeetingFilter = { status, sort, page, size: 10 }
  const meetings = useQuery({
    queryKey: meetingKeys.list('team-' + teamId, filter),
    queryFn: ({ signal }) => meetingsApi.ofTeam(teamId, filter, signal),
    placeholderData: keepPreviousData,
  })
  return (
    <section aria-label="Cuộc họp của nhóm" className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h2 className="text-lg font-semibold">Cuộc họp</h2>
        <Tabs value={tab} onValueChange={(value) => { setPage(0); setTab(value as MeetingTab) }}>
          <TabsList aria-label="Trạng thái cuộc họp">
            {(Object.keys(MEETING_TABS) as MeetingTab[]).map((key) => <TabsTrigger key={key} value={key} className="px-3">{MEETING_TABS[key].label}</TabsTrigger>)}
          </TabsList>
        </Tabs>
      </div>
      {meetings.isPending ? <Skeleton className="h-32" aria-label="Đang tải cuộc họp" />
        : meetings.isError ? <LoadError error={meetings.error} onRetry={() => void meetings.refetch()} />
        : meetings.data.content.length === 0 ? <EmptyState icon={CalendarDays} title={empty} />
        : <><MeetingList meetings={meetings.data.content} showTeam={false} /><Pager page={page} totalPages={meetings.data.page.totalPages} onChange={setPage} /></>}
    </section>
  )
}
