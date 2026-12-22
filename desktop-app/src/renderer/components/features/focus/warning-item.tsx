import type { ReactNode } from 'react'
import { Badge } from '@/components/ui/badge'
import type { WarningDto } from '@/lib/api/focus'
import { SIGNAL_LABELS, WARNING_STATUS_LABELS, warningApp, warningPeriod } from '@/lib/focus/labels'
import { formatClockTime } from '@/lib/format'

/** Chi tiết một cảnh báo và giải trình của nó. `children` là các nút thao tác của màn hình đang dùng. */
export function WarningItem({ warning, children }: { warning: WarningDto; children?: ReactNode }) {
  const { dispute } = warning
  const signal = SIGNAL_LABELS[warning.signal]
  const app = warningApp(warning)
  return (
    <article aria-label={`${signal} lúc ${formatClockTime(warning.startedAt)}`} className="space-y-3 rounded-lg border bg-card p-4">
      <header className="flex flex-wrap items-center justify-between gap-2">
        <h3 className="font-medium">
          {signal}{app && <span className="text-muted-foreground"> ({app})</span>}
        </h3>
        <Badge variant={warning.status === 'RAISED' ? 'default' : 'secondary'}>{WARNING_STATUS_LABELS[warning.status]}</Badge>
      </header>
      <p className="text-sm text-muted-foreground">{warningPeriod(warning)}</p>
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
