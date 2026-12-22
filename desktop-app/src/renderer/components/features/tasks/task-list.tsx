import { Link } from 'react-router'
import { DueText, PriorityBadge, TaskStatusBadge } from '@/components/features/tasks/task-badges'
import { Badge } from '@/components/ui/badge'
import type { TaskSummary } from '@/lib/api/tasks'

/** Danh sách việc dạng bảng gọn. `show`: hiện nhóm (việc của tôi) hay người phụ trách (việc của nhóm). */
export function TaskList({ tasks, show }: { tasks: TaskSummary[]; show: 'team' | 'assignee' }) {
  return (
    <ul aria-label="Danh sách công việc" className="divide-y rounded-lg border bg-card">
      {tasks.map((task) => (
        <li key={task.taskId} className="flex flex-wrap items-center gap-x-5 gap-y-2 px-5 py-3.5">
          <div className="min-w-0 flex-1 basis-72 space-y-0.5">
            <Link to={'/tasks/' + encodeURIComponent(task.taskId)} className="font-medium hover:text-primary hover:underline">{task.title}</Link>
            <p className="truncate text-sm text-muted-foreground">
              {show === 'team' ? task.teamName : task.assignee?.displayName ?? 'Chưa giao'}{task.meetingTitle && <>, từ cuộc họp {task.meetingTitle}</>}
            </p>
          </div>
          <PriorityBadge priority={task.priority} />
          {task.overdue && <Badge variant="live">Quá hạn</Badge>}
          <DueText dueAt={task.dueAt} overdue={task.overdue} className="w-32" />
          <span className="w-24"><TaskStatusBadge status={task.status} /></span>
        </li>
      ))}
    </ul>
  )
}
