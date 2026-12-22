import { cn } from 'cn'
import { Badge } from '@/components/ui/badge'
import type { Priority, TaskStatus } from '@/lib/api/tasks'
import { formatDateTime, formatShortDate, formatTime } from '@/lib/format'
import { PRIORITY_LABELS, TASK_STATUS_LABELS } from '@/lib/tasks/labels'

const STATUS_VARIANT = {
  SUGGESTED: 'warning', OPEN: 'outline', IN_PROGRESS: 'info', DONE: 'success', REJECTED: 'secondary', CANCELLED: 'secondary',
} as const

export function TaskStatusBadge({ status }: { status: TaskStatus }) {
  return <Badge variant={STATUS_VARIANT[status]}>{TASK_STATUS_LABELS[status]}</Badge>
}

/** Chỉ hiện khi khác mức thường, để việc gấp nổi lên. */
export function PriorityBadge({ priority }: { priority: Priority }) {
  if (priority === 'MEDIUM') return null
  return <Badge variant={priority === 'HIGH' ? 'live' : 'secondary'}>{PRIORITY_LABELS[priority]}</Badge>
}

export function DueText({ dueAt, overdue, className }: { dueAt?: string | null; overdue: boolean; className?: string }) {
  if (!dueAt) return <span className={cn('text-sm text-muted-foreground', className)}>Chưa có hạn</span>
  return <time dateTime={dueAt} title={formatDateTime(dueAt)} className={cn('text-sm', overdue ? 'font-medium text-destructive' : 'text-muted-foreground', className)}>
    Hạn {formatTime(dueAt)} {formatShortDate(dueAt)}
  </time>
}
