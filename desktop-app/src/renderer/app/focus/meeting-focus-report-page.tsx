import { useQuery } from '@tanstack/react-query'
import { Link, useNavigate, useParams } from 'react-router'
import { FocusTimeline } from '@/components/features/focus/focus-timeline'
import { PageHeader } from '@/components/features/shell/page-header'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/skeleton'
import { ApiError } from '@/lib/api/errors'
import {
  anonymousSummaryOf,
  focusApi,
  focusKeys,
  type AnonymousSummary,
  type ParticipantReportDto,
  type SignalType,
} from '@/lib/api/focus'
import { hasNoCameraData, SIGNAL_LABELS } from '@/lib/focus/labels'
import { formatDateTime, formatDuration, formatPercent } from '@/lib/format'

/** SCR-16 Báo cáo tập trung của cuộc họp, chỉ chủ trì (UC-FOCUS-05 bước 5). */
export function MeetingFocusReportPage() {
  const { meetingId = '' } = useParams()
  const navigate = useNavigate()
  const report = useQuery({ queryKey: focusKeys.report(meetingId), queryFn: () => focusApi.meetingReport(meetingId) })
  const pending = report.data?.participants.reduce((total, person) => total + (person.pendingDisputes ?? 0), 0) ?? 0
  const personPath = (userId: string) => encodeURIComponent(userId)
  return (
    <section className="space-y-6">
      <PageHeader title="Báo cáo tập trung" back={{ to: '/meetings/' + encodeURIComponent(meetingId), label: 'Cuộc họp' }}
        description={report.isSuccess && (
          <p>
            Hạn giải trình {formatDateTime(report.data.disputeDeadline)}. Hạn xử lý giải trình {formatDateTime(report.data.reviewDeadline)},
            sau đó dữ liệu từng người bị xóa.
          </p>
        )} />
      {report.isPending && <Skeleton className="h-60" aria-label="Đang tải báo cáo tập trung" />}
      {report.isError && <ReportError error={report.error} onRetry={() => void report.refetch()} />}
      {report.isSuccess && report.data.participants.length === 0 && (
        <p>Không có ai được giám sát trong cuộc họp này.</p>
      )}
      {report.isSuccess && report.data.participants.length > 0 && <>
        {pending > 0 && <p className="rounded-lg bg-warning/12 p-4 font-medium">{pending} giải trình đang chờ bạn xử lý.</p>}
        <ParticipantTable participants={report.data.participants} pathOf={personPath} />
        <section aria-label="Dòng thời gian cảnh báo" className="space-y-3">
          <h2 className="text-lg font-semibold">Cảnh báo theo thời gian</h2>
          <FocusTimeline report={report.data} onSelect={(userId) => void navigate(personPath(userId))} />
        </section>
      </>}
    </section>
  )
}

function ParticipantTable({ participants, pathOf }: { participants: ParticipantReportDto[]; pathOf(userId: string): string }) {
  return (
    <div className="overflow-x-auto rounded-lg border bg-card px-5 py-2">
    <table className="w-full text-sm">
      <thead className="text-left text-muted-foreground">
        <tr>
          <th className="py-2 font-normal">Người tham gia</th>
          <th className="py-2 font-normal">Thời gian tập trung</th>
          <th className="py-2 font-normal">Được giám sát</th>
          <th className="py-2 font-normal">Tự tạm dừng</th>
          <th className="py-2 font-normal">Cảnh báo</th>
          <th className="py-2 font-normal">Giải trình chờ xử lý</th>
        </tr>
      </thead>
      <tbody className="tabular-nums">
        {participants.map((person) => (
          <tr key={person.userId} className="border-t">
            <td className="py-2.5">
              <Link to={pathOf(person.userId)} className="font-medium underline">{person.displayName}</Link>
              {hasNoCameraData(person) && <span className="block text-xs text-muted-foreground">Không có dữ liệu camera</span>}
            </td>
            <td className="py-2.5">{formatPercent(person.focusRatio)}</td>
            <td className="py-2.5">{formatDuration(person.monitoredSeconds)}</td>
            <td className="py-2.5">{formatDuration(person.selfPausedSeconds)}</td>
            <td className="py-2.5">{Object.values(person.warningCounts).reduce((total, count) => total + count, 0)}</td>
            <td className="py-2.5">{person.pendingDisputes ?? 0}</td>
          </tr>
        ))}
      </tbody>
    </table>
    </div>
  )
}

function ReportError({ error, onRetry }: { error: Error; onRetry(): void }) {
  const summary = anonymousSummaryOf(error)
  // 403, 404, 410 thử lại không đổi kết quả. 409 là báo cáo chưa tạo xong, thử lại được.
  const final = error instanceof ApiError && [403, 404, 410].includes(error.status)
  return (
    <div className="space-y-4">
      <div role="alert" className="space-y-2">
        <p>{error.message}</p>
        {!final && <Button onClick={onRetry}>Thử lại</Button>}
      </div>
      {summary && <Summary summary={summary} />}
    </div>
  )
}

/** Phần còn lại sau khi dữ liệu từng người bị xóa (UC-FOCUS-05 E2). */
function Summary({ summary }: { summary: AnonymousSummary }) {
  const counts = Object.entries(summary.warningCounts ?? {}) as [SignalType, number][]
  return (
    <section aria-label="Số liệu chung" className="space-y-3 rounded-lg border bg-card p-5">
      <h2 className="font-semibold">Số liệu chung còn giữ lại, không có tên</h2>
      <dl className="grid grid-cols-2 gap-x-6 gap-y-2 text-sm">
        <dt className="text-muted-foreground">Số người được giám sát</dt>
        <dd>{summary.monitoredParticipants ?? 0}</dd>
        {summary.averageFocusRatio !== undefined && <>
          <dt className="text-muted-foreground">Thời gian tập trung trung bình</dt>
          <dd>{formatPercent(summary.averageFocusRatio)}</dd>
        </>}
        {counts.map(([signal, count]) => (
          <div key={signal} className="contents">
            <dt className="text-muted-foreground">{SIGNAL_LABELS[signal]}</dt>
            <dd>{count} cảnh báo</dd>
          </div>
        ))}
      </dl>
    </section>
  )
}
