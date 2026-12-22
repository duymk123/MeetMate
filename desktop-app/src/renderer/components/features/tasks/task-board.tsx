import { useQueryClient } from '@tanstack/react-query'
import { cn } from 'cn'
import { useState } from 'react'
import { Link } from 'react-router'
import { Avatar } from '@/components/features/shell/avatar'
import { DueText, PriorityBadge } from '@/components/features/tasks/task-badges'
import { Badge } from '@/components/ui/badge'
import { useAction } from '@/hooks/use-api'
import { taskKeys, tasksApi, type TaskSummary } from '@/lib/api/tasks'
import { actionBetween, BOARD_COLUMNS, TASK_STATUS_LABELS, type BoardColumn } from '@/lib/tasks/labels'

/**
 * Kanban (UC-TASK-06 A1). Thẻ chỉ thả được vào cột mà máy trạng thái cho phép (UC-TASK-05 E2). Bàn phím dùng nút đổi
 * trạng thái ở chi tiết việc.
 */
export function TaskBoard({ tasks, userId, manager }: { tasks: TaskSummary[]; userId: string; manager: boolean }) {
  const client = useQueryClient()
  const { busy, run } = useAction()
  const [dragged, drag] = useState<TaskSummary | null>(null)
  const drop = (column: BoardColumn) => {
    const task = dragged
    drag(null)
    const action = task && actionBetween(task.status, column)
    if (!task || !action) return
    void run(async () => {
      try {
        await tasksApi.change(task.taskId, action, task.version)
      } finally {
        await client.invalidateQueries({ queryKey: taskKeys.all })
      }
    })
  }
  return (
    <div className="grid grid-cols-3 items-start gap-4" aria-busy={busy}>
      {BOARD_COLUMNS.map((column) => {
        const items = tasks.filter((task) => task.status === column)
        const target = !!dragged && actionBetween(dragged.status, column) !== null
        return (
          <section key={column} aria-label={TASK_STATUS_LABELS[column]}
            onDragOver={(event) => { if (target) event.preventDefault() }}
            onDrop={(event) => { event.preventDefault(); drop(column) }}
            className={cn('min-h-64 space-y-2.5 rounded-lg bg-muted/70 p-3', target && 'bg-primary/10 outline-2 outline-primary outline-dashed')}>
            <h2 className="flex items-center justify-between px-1 text-sm font-semibold">{TASK_STATUS_LABELS[column]}<span className="font-normal text-muted-foreground tabular-nums">{items.length}</span></h2>
            <ul className="space-y-2.5">
              {items.map((task) => {
                // Chủ trì cuộc họp nguồn cũng đổi được (BR-TASK-03) nhưng danh sách không trả thông tin này; họ dùng chi tiết việc.
                const movable = !busy && (manager || task.assignee?.userId === userId)
                return (
                  <li key={task.taskId} draggable={movable} onDragStart={() => drag(task)} onDragEnd={() => drag(null)}
                    className={cn('space-y-2 rounded-md border bg-card p-3', movable && 'cursor-grab active:cursor-grabbing', dragged?.taskId === task.taskId && 'opacity-50')}>
                    <Link draggable={false} to={'/tasks/' + encodeURIComponent(task.taskId)} className="block text-sm font-medium hover:text-primary hover:underline">{task.title}</Link>
                    <div className="flex flex-wrap items-center gap-1.5"><PriorityBadge priority={task.priority} />{task.overdue && <Badge variant="live">Quá hạn</Badge>}</div>
                    <div className="flex items-center justify-between gap-2 text-xs">
                      {task.assignee ? <span className="flex min-w-0 items-center gap-1.5"><Avatar name={task.assignee.displayName} url={task.assignee.avatarUrl} className="size-5 text-[0.6rem]" /><span className="truncate">{task.assignee.displayName}</span></span>
                        : <span className="text-muted-foreground">Chưa giao</span>}
                      <DueText dueAt={task.dueAt} overdue={task.overdue} className="shrink-0 text-xs" />
                    </div>
                  </li>
                )
              })}
            </ul>
          </section>
        )
      })}
    </div>
  )
}
