import { useQuery } from '@tanstack/react-query'
import { useParams } from 'react-router'
import { FocusReportSummary } from '@/components/features/focus/focus-report-summary'
import { MyWarningList } from '@/components/features/focus/my-warning-list'
import { PageHeader } from '@/components/features/shell/page-header'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/skeleton'
import { ApiError } from '@/lib/api/errors'
import { focusApi, focusKeys } from '@/lib/api/focus'
import { formatDateTime } from '@/lib/format'

/** SCR-17, phần chi tiết một cuộc họp: báo cáo và cảnh báo của tôi (UC-FOCUS-06 bước 2, UC-FOCUS-07). */
export function MyFocusMeetingPage() {
  const { meetingId = '' } = useParams()
  const detail = useQuery({ queryKey: focusKeys.myMeeting(meetingId), queryFn: () => focusApi.myMeeting(meetingId) })
  // 404, 410: dữ liệu không còn, thử lại không đổi kết quả.
  const gone = detail.error instanceof ApiError && (detail.error.status === 404 || detail.error.status === 410)
  return (
    <section className="mx-auto max-w-4xl space-y-6">
      <PageHeader title={detail.data?.meetingTitle ?? 'Dữ liệu tập trung'} back={{ to: '/focus/me', label: 'Danh sách cuộc họp' }}
        description={detail.data?.disputeDeadline && <p>Hạn giải trình {formatDateTime(detail.data.disputeDeadline)}</p>} />
      {detail.isPending && <Skeleton className="h-40" aria-label="Đang tải dữ liệu giám sát" />}
      {detail.isError && (
        <div role="alert" className="space-y-2">
          <p>{detail.error.message}</p>
          {!gone && <Button onClick={() => void detail.refetch()}>Thử lại</Button>}
        </div>
      )}
      {detail.isSuccess && <>
        {detail.data.report && <FocusReportSummary report={detail.data.report} />}
        {!detail.data.report && (
          <p>{detail.data.disputeDeadline
            ? 'Bạn không có khoảng thời gian nào được giám sát trong cuộc họp này.'
            : 'Báo cáo có sau khi cuộc họp kết thúc.'}</p>
        )}
        <h2 className="text-lg font-semibold">Cảnh báo</h2>
        <MyWarningList detail={detail.data} />
      </>}
    </section>
  )
}
