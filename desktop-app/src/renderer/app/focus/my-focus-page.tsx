import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { Focus } from 'lucide-react'
import { useState } from 'react'
import { Link } from 'react-router'
import { PageHeader } from '@/components/features/shell/page-header'
import { EmptyState, LoadError } from '@/components/features/shell/states'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/skeleton'
import { focusApi, focusKeys, type MyFocusMeeting } from '@/lib/api/focus'
import { formatDateTime } from '@/lib/format'

/** SCR-17 Dữ liệu tập trung của tôi: các cuộc họp từng được giám sát còn dữ liệu (UC-FOCUS-06 bước 1). */
export function MyFocusPage() {
  const [page, setPage] = useState(0)
  const meetings = useQuery({
    queryKey: focusKeys.myMeetings(page),
    queryFn: () => focusApi.myMeetings(page),
    placeholderData: keepPreviousData,
  })
  const totalPages = Math.max(meetings.data?.page.totalPages ?? 1, 1)
  return (
    <section className="mx-auto max-w-4xl space-y-6">
      <PageHeader title="Dữ liệu tập trung của tôi"
        description="Chỉ bạn và chủ trì cuộc họp xem được. Dữ liệu từng người bị xóa khi hết hạn giải trình và hạn xử lý." />
      {meetings.isPending && <Skeleton className="h-20" aria-label="Đang tải danh sách cuộc họp" />}
      {meetings.isError && (
        <LoadError error={meetings.error} onRetry={() => void meetings.refetch()} />
      )}
      {meetings.data?.content.length === 0 && <EmptyState icon={Focus} title="Chưa có cuộc họp nào còn dữ liệu giám sát của bạn." />}
      {meetings.data && meetings.data.content.length > 0 && (
        <ul className="divide-y overflow-hidden rounded-lg border bg-card">
          {meetings.data.content.map((meeting) => <li key={meeting.meetingId}><MeetingRow meeting={meeting} /></li>)}
        </ul>
      )}
      {(totalPages > 1 || page > 0) && (
        <nav aria-label="Phân trang" className="flex items-center gap-3">
          <Button variant="outline" size="sm" disabled={page === 0} onClick={() => setPage(page - 1)}>Trang trước</Button>
          <span className="text-sm">Trang {page + 1}/{Math.max(totalPages, page + 1)}</span>
          <Button variant="outline" size="sm" disabled={page + 1 >= totalPages} onClick={() => setPage(page + 1)}>
            Trang sau
          </Button>
        </nav>
      )}
    </section>
  )
}

function MeetingRow({ meeting }: { meeting: MyFocusMeeting }) {
  return (
    <Link to={'/focus/me/' + encodeURIComponent(meeting.meetingId)}
      className="flex items-center justify-between gap-4 px-5 py-4 hover:bg-accent">
      <span>
        <strong>{meeting.meetingTitle}</strong>
        <span className="block text-sm text-muted-foreground">
          {meeting.endedAt ? 'Kết thúc ' + formatDateTime(meeting.endedAt) : 'Đang diễn ra'}
        </span>
      </span>
      <span className="text-right text-sm">
        {meeting.warningCount} cảnh báo
        {meeting.warningCount > 0 && meeting.disputeDeadline && (
          <span className="block text-muted-foreground">Hạn giải trình {formatDateTime(meeting.disputeDeadline)}</span>
        )}
      </span>
    </Link>
  )
}
