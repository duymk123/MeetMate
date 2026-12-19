import type { ParticipantReportDto, SignalType } from '@/lib/api/focus'
import { SIGNAL_LABELS } from '@/lib/focus/labels'
import { formatDuration } from '@/lib/format'

const percent = new Intl.NumberFormat('vi-VN', { style: 'percent', maximumFractionDigits: 1 })
const SIGNALS = Object.keys(SIGNAL_LABELS) as SignalType[]

/** Số liệu báo cáo của một người. Người đó và chủ trì thấy cùng nội dung (UC-FOCUS-06 bước 2). */
export function FocusReportSummary({ report }: { report: ParticipantReportDto }) {
  const counted = SIGNALS.filter((signal) => report.warningCounts[signal])
  const noCamera = report.unavailableSignals?.some((signal) => signal === 'S2_ABSENT' || signal === 'S3_NOT_LOOKING')
  return (
    <section aria-label="Báo cáo" className="space-y-4 rounded-lg border p-4">
      <dl className="grid grid-cols-3 gap-4">
        <div>
          <dt className="text-sm text-muted-foreground">Thời gian tập trung</dt>
          <dd className="text-2xl font-semibold">{percent.format(report.focusRatio)}</dd>
        </div>
        <div>
          <dt className="text-sm text-muted-foreground">Được giám sát</dt>
          <dd className="text-lg">{formatDuration(report.monitoredSeconds)}</dd>
        </div>
        <div>
          <dt className="text-sm text-muted-foreground">Tự tạm dừng</dt>
          <dd className="text-lg">{formatDuration(report.selfPausedSeconds)}</dd>
        </div>
      </dl>
      {counted.length > 0 && (
        <table className="w-full text-sm">
          <thead className="text-left text-muted-foreground">
            <tr>
              <th className="py-1 font-normal">Tín hiệu</th>
              <th className="py-1 font-normal">Số cảnh báo</th>
              <th className="py-1 font-normal">Tổng thời gian</th>
            </tr>
          </thead>
          <tbody>
            {counted.map((signal) => (
              <tr key={signal} className="border-t">
                <td className="py-1">{SIGNAL_LABELS[signal]}</td>
                <td className="py-1">{report.warningCounts[signal]}</td>
                <td className="py-1">{formatDuration(report.distractedSeconds[signal] ?? 0)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
      {noCamera && <p className="text-sm text-muted-foreground">Không có dữ liệu camera.</p>}
    </section>
  )
}
