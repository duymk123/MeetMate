import type { ReactNode } from 'react'
import { Badge } from '@/components/ui/badge'
import type { WarningDto } from '@/lib/api/focus'
import { APP_CATEGORY_LABELS, SIGNAL_LABELS, WARNING_STATUS_LABELS } from '@/lib/focus/labels'
import { formatClockTime, formatDuration } from '@/lib/format'

function period({ startedAt, endedAt, durationSeconds }: WarningDto): string {
  if (!endedAt) return `Từ ${formatClockTime(startedAt)}, chưa kết thúc`
  const length = durationSeconds == null ? '' : `, kéo dài ${formatDuration(durationSeconds)}`
  return `${formatClockTime(startedAt)} đến ${formatClockTime(endedAt)}${length}`
}

/** Chi tiết một cảnh báo và giải trình của nó. `children` là các nút thao tác của màn hình đang dùng. */
export function WarningItem({ warning, children }: { warning: WarningDto; children?: ReactNode }) {
  const { dispute } = warning
  const signal = SIGNAL_LABELS[warning.signal]
  // Server chỉ giữ mục danh mục, không có tên cửa sổ hay tên tiến trình (BR-FOCUS-01).
  const app = warning.catalogItemName ?? (warning.appCategory ? APP_CATEGORY_LABELS[warning.appCategory] : null)
  return (
    <article aria-label={`${signal} lúc ${formatClockTime(warning.startedAt)}`} className="space-y-3 rounded-lg border p-4">
      <header className="flex flex-wrap items-center justify-between gap-2">
        <h3 className="font-medium">
          {signal}{app && <span className="text-muted-foreground"> · {app}</span>}
        </h3>
        <Badge variant={warning.status === 'RAISED' ? 'default' : 'secondary'}>{WARNING_STATUS_LABELS[warning.status]}</Badge>
      </header>
      <p className="text-sm text-muted-foreground">{period(warning)}</p>
      {dispute && (
        <dl className="space-y-1 rounded-md bg-muted p-3 text-sm">
          <dt className="font-medium">Lý do giải trình</dt>
          <dd className="break-words whitespace-pre-wrap">{dispute.reason}</dd>
          {dispute.response && <>
            <dt className="pt-1 font-medium">Phản hồi của chủ trì</dt>
            <dd className="break-words whitespace-pre-wrap">{dispute.response}</dd>
          </>}
        </dl>
      )}
      {children}
    </article>
  )
}
