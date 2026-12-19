import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { Link, useParams } from 'react-router'
import { FocusReportSummary } from '@/components/features/focus/focus-report-summary'
import { ResolveDisputeForm } from '@/components/features/focus/resolve-dispute-form'
import { WarningItem } from '@/components/features/focus/warning-item'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/skeleton'
import { ApiError } from '@/lib/api/errors'
import { focusApi, focusKeys } from '@/lib/api/focus'
import { formatDateTime } from '@/lib/format'

/** SCR-16, phần chi tiết một người: từng cảnh báo và xử lý giải trình (UC-FOCUS-05 A1, UC-FOCUS-08). */
export function ParticipantFocusPage() {
  const { meetingId = '', userId = '' } = useParams()
  const client = useQueryClient()
  const detail = useQuery({
    queryKey: focusKeys.participant(meetingId, userId),
    queryFn: () => focusApi.participantReport(meetingId, userId),
  })
  // Hạn xử lý chỉ có trong báo cáo cả cuộc họp, thường đã nằm trong cache khi vào từ bảng.
  const report = useQuery({ queryKey: focusKeys.report(meetingId), queryFn: () => focusApi.meetingReport(meetingId) })
  const reviewDeadline = report.data?.reviewDeadline
  // Chỉ để ẩn form khi đã quá hạn. Server kiểm hạn theo đồng hồ của server.
  const [openedAt] = useState(() => Date.now())
  const closed = reviewDeadline !== undefined && openedAt >= Date.parse(reviewDeadline)
  const deadline = reviewDeadline
    && (closed ? 'Đã hết hạn xử lý giải trình' : `Hạn xử lý giải trình ${formatDateTime(reviewDeadline)}`)
  const final = detail.error instanceof ApiError && [403, 404, 410].includes(detail.error.status)
  const person = detail.data?.report?.displayName
    ?? report.data?.participants.find((item) => item.userId === userId)?.displayName

  return (
    <section className="max-w-3xl space-y-5">
      <Link to={`/meetings/${encodeURIComponent(meetingId)}/focus-report`} className="text-sm underline">Báo cáo cả cuộc họp</Link>
      {detail.isPending && <Skeleton className="h-40" aria-label="Đang tải báo cáo của người tham gia" />}
      {detail.isError && (
        <div role="alert" className="space-y-2">
          <p>{detail.error.message}</p>
          {!final && <Button onClick={() => void detail.refetch()}>Thử lại</Button>}
        </div>
      )}
      {detail.isSuccess && <>
        <header className="space-y-1">
          <h1 className="text-2xl font-semibold">{person ?? 'Người tham gia'}</h1>
          <p className="text-sm text-muted-foreground">
            {[detail.data.meetingTitle, deadline].filter(Boolean).join(' · ')}
          </p>
        </header>
        {detail.data.report
          ? <FocusReportSummary report={detail.data.report} />
          : <p>Người này không có khoảng thời gian nào được giám sát.</p>}
        <h2 className="text-lg font-semibold">Cảnh báo</h2>
        {detail.data.warnings.length === 0 && <p>Không có cảnh báo nào.</p>}
        <ul className="space-y-3">
          {detail.data.warnings.map((warning) => (
            <li key={warning.warningId}>
              {closed
                ? <WarningItem warning={warning} />
                // Bỏ cảnh báo làm số liệu của người này đổi ở cả hai màn hình.
                : <ResolveDisputeForm warning={warning}
                    onSettled={() => void client.invalidateQueries({ queryKey: focusKeys.report(meetingId) })} />}
            </li>
          ))}
        </ul>
      </>}
    </section>
  )
}
