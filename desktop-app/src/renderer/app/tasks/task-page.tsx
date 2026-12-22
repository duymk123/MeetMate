import { useQuery, useQueryClient } from '@tanstack/react-query'
import { Check, Pencil, Play, Quote, RotateCcw } from 'lucide-react'
import { useState } from 'react'
import { Link, useParams } from 'react-router'
import { toast } from 'sonner'
import { ConfirmDialog } from '@/components/features/shell/confirm-dialog'
import { Field } from '@/components/features/shell/field'
import { PageHeader, Panel } from '@/components/features/shell/page-header'
import { LoadError } from '@/components/features/shell/states'
import { TaskStatusBadge } from '@/components/features/tasks/task-badges'
import { TaskForm } from '@/components/features/tasks/task-form'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/skeleton'
import { Textarea } from '@/components/ui/textarea'
import { useAction, useSession } from '@/hooks/use-api'
import { useMembers } from '@/hooks/use-members'
import type { TeamMember } from '@/lib/api/team-members'
import { taskKeys, tasksApi, type TaskAction, type TaskDetail, type TaskHistoryEntry, type TaskInput, type TaskStatus } from '@/lib/api/tasks'
import { formatDateTime, formatOffset } from '@/lib/format'
import { PRIORITY_LABELS, TASK_STATUS_LABELS } from '@/lib/tasks/labels'

const DONE_MESSAGE: Record<TaskAction, string> = {
  start: 'Đã chuyển sang đang làm.', complete: 'Đã hoàn thành việc.', reopen: 'Đã mở lại việc.', cancel: 'Đã hủy việc.',
}

/** SCR-15 Chi tiết công việc: sửa, đổi trạng thái, ghi chú, lịch sử, nguồn gốc (UC-TASK-04, 05, 06, 08). */
export function TaskPage() {
  const { taskId = '' } = useParams()
  const task = useQuery({ queryKey: taskKeys.detail(taskId), queryFn: ({ signal }) => tasksApi.detail(taskId, signal) })
  if (task.isPending) return <Skeleton className="h-72" aria-label="Đang tải công việc" />
  if (task.isError) return <LoadError error={task.error} onRetry={() => void task.refetch()} />
  return <TaskView key={taskId} task={task.data} />
}

function TaskView({ task }: { task: TaskDetail }) {
  const client = useQueryClient()
  const { busy, run } = useAction()
  const members = useMembers(task.teamId)
  const [editing, setEditing] = useState(false)
  const [asking, ask] = useState<'cancel' | 'reopen' | null>(null)
  const [reason, setReason] = useState('')
  const { permissions, status } = task

  const store = (saved: TaskDetail, message: string) => {
    client.setQueryData(taskKeys.detail(task.taskId), saved)
    void client.invalidateQueries({ queryKey: taskKeys.all })
    toast.success(message)
  }
  // Người khác vừa đổi (CONCURRENT_UPDATE, INVALID_*): tải bản mới để người dùng thấy trạng thái đúng.
  const write = (action: () => Promise<TaskDetail>, message: string, after: () => void) => run(async () => {
    try {
      return await action()
    } catch (error) {
      void client.invalidateQueries({ queryKey: taskKeys.detail(task.taskId) })
      throw error
    }
  }, (saved) => { store(saved, message); after() })
  const change = (action: TaskAction) => write(() => tasksApi.change(task.taskId, action, task.version, reason.trim() || undefined), DONE_MESSAGE[action],
    () => { ask(null); setReason('') })
  const save = (input: TaskInput) => write(() => tasksApi.update(task.taskId, { ...input, version: task.version }), 'Đã lưu việc.', () => setEditing(false))
  const source = task.source
  const meetingId = source?.meetingId ?? task.meetingId

  return <section className="space-y-6">
    <PageHeader title={task.title} back={{ to: '/tasks', label: 'Công việc' }}
      badges={<><TaskStatusBadge status={status} />{task.overdue && <Badge variant="live">Quá hạn</Badge>}</>}
      description={task.teamName}
      actions={!editing && <>
        {permissions.canCancel && (status === 'OPEN' || status === 'IN_PROGRESS') && <Button variant="ghost" disabled={busy} onClick={() => ask('cancel')}>Hủy việc</Button>}
        {permissions.canEdit && <Button variant="outline" disabled={busy || !members.isSuccess} onClick={() => setEditing(true)}><Pencil aria-hidden />Sửa</Button>}
        {permissions.canChangeStatus && status === 'OPEN' && <Button disabled={busy} onClick={() => void change('start')}><Play aria-hidden />Bắt đầu</Button>}
        {permissions.canChangeStatus && status === 'IN_PROGRESS' && <Button disabled={busy} onClick={() => void change('complete')}><Check aria-hidden />Hoàn thành</Button>}
        {permissions.canChangeStatus && status === 'DONE' && <Button variant="outline" disabled={busy} onClick={() => ask('reopen')}><RotateCcw aria-hidden />Mở lại</Button>}
        {permissions.canReview && status === 'SUGGESTED' && meetingId && <Button asChild><Link to={'/meetings/' + encodeURIComponent(meetingId) + '/task-suggestions'}>Duyệt việc này</Link></Button>}
      </>} />
    <div className="grid items-start gap-5 lg:grid-cols-[minmax(0,1fr)_22rem]">
      <div className="space-y-5">
        <Panel title={editing ? 'Sửa việc' : undefined}>
          {editing ? <TaskForm key={task.version} defaults={task} members={members.data ?? []} busy={busy} submitLabel="Lưu" onSubmit={(input) => void save(input)} onCancel={() => setEditing(false)} />
            : <dl className="grid grid-cols-[9rem_minmax(0,1fr)] gap-x-4 gap-y-3 text-sm">
              <dt className="text-muted-foreground">Người phụ trách</dt><dd className="font-medium">{task.assignee?.displayName ?? 'Chưa giao'}</dd>
              <dt className="text-muted-foreground">Hạn</dt><dd className={task.overdue ? 'font-medium text-destructive' : undefined}>{task.dueAt ? formatDateTime(task.dueAt) + (task.overdue ? ', đã quá hạn' : '') : 'Chưa có hạn'}</dd>
              <dt className="text-muted-foreground">Ưu tiên</dt><dd>{PRIORITY_LABELS[task.priority]}</dd>
              <dt className="text-muted-foreground">Mô tả</dt><dd className="break-words whitespace-pre-wrap">{task.description || 'Chưa có mô tả'}</dd>
              <dt className="text-muted-foreground">Tạo lúc</dt><dd>{formatDateTime(task.createdAt)}{task.createdBy?.displayName && ' bởi ' + task.createdBy.displayName}</dd>
            </dl>}
        </Panel>
        {meetingId && <Panel title="Nguồn gốc">
          <p className="text-sm">Từ cuộc họp <Link className="font-medium text-primary underline" to={'/meetings/' + encodeURIComponent(meetingId) + '/minutes'}>{source?.meetingTitle ?? task.meetingTitle ?? 'xem biên bản'}</Link>{source?.meetingDate && ', ' + formatDateTime(source.meetingDate)}</p>
          {source?.quote && <blockquote className="flex gap-3 rounded-md bg-muted/70 p-3 text-sm">
            <Quote className="mt-0.5 size-4 shrink-0 text-primary" aria-hidden />
            <div className="space-y-1"><p>{source.quote}</p>
              <p className="flex flex-wrap gap-x-3 text-muted-foreground">
                {source.speakerName && <span>{source.speakerName}</span>}{source.startMs != null && <span className="tabular-nums">{formatOffset(source.startMs)}</span>}
                {source.segmentIds[0] && <Link className="text-primary underline" to={'/meetings/' + encodeURIComponent(meetingId) + '?segmentId=' + encodeURIComponent(source.segmentIds[0])}>Nghe lại đoạn này</Link>}
              </p></div>
          </blockquote>}
        </Panel>}
      </div>
      <History task={task} members={members.data ?? []} />
    </div>
    <ConfirmDialog open={asking !== null} title={asking === 'cancel' ? 'Hủy việc này?' : 'Mở lại việc này?'} busy={busy} destructive={asking === 'cancel'}
      description={asking === 'cancel' ? 'Người phụ trách sẽ được báo. Việc đã hủy không mở lại được.' : 'Việc quay về trạng thái đang làm.'}
      confirmLabel={asking === 'cancel' ? 'Hủy việc' : 'Mở lại'} cancelLabel="Đóng" onConfirm={() => { if (asking) void change(asking) }} onClose={() => { ask(null); setReason('') }}>
      <Field id="task-reason" label="Lý do (tùy chọn)"><Textarea id="task-reason" maxLength={500} value={reason} onChange={(event) => setReason(event.target.value)} /></Field>
    </ConfirmDialog>
  </section>
}

const FIELD_LABELS = { title: 'tên việc', description: 'mô tả', assigneeId: 'người phụ trách', dueAt: 'hạn', priority: 'ưu tiên', status: 'trạng thái' } as const

function describe(entry: TaskHistoryEntry, members: TeamMember[]): string {
  if (entry.kind === 'CREATED') return 'tạo việc'
  if (entry.kind === 'NOTE') return 'ghi chú'
  const show = (value?: string | null): string => {
    if (!value) return 'trống'
    switch (entry.field) {
      case 'assigneeId': return members.find((member) => member.userId === value)?.displayName ?? 'người đã rời nhóm'
      case 'dueAt': return formatDateTime(value)
      case 'priority': return PRIORITY_LABELS[value as keyof typeof PRIORITY_LABELS]?.toLowerCase() ?? value
      case 'status': return TASK_STATUS_LABELS[value as TaskStatus]?.toLowerCase() ?? value
      default: return value
    }
  }
  const field = entry.field ?? 'status'
  if (field === 'description') return 'sửa mô tả'
  return `đổi ${FIELD_LABELS[field]} từ ${show(entry.oldValue)} sang ${show(entry.newValue)}`
}

function History({ task, members }: { task: TaskDetail; members: TeamMember[] }) {
  const client = useQueryClient()
  const userId = useSession().user?.userId
  const { busy, run } = useAction()
  const [note, setNote] = useState('')
  const key = taskKeys.history(task.taskId)
  const history = useQuery({ queryKey: key, queryFn: ({ signal }) => tasksApi.history(task.taskId, signal) })
  const entries = [...(history.data ?? [])].sort((a, b) => b.changedAt.localeCompare(a.changedAt))
  const add = () => run(() => tasksApi.addNote(task.taskId, note.trim()), () => {
    setNote('')
    void client.invalidateQueries({ queryKey: key })
  })
  return <Panel title="Lịch sử">
    {task.assignee?.userId === userId && <form className="space-y-2" onSubmit={(event) => { event.preventDefault(); if (note.trim()) void add() }}>
      <Textarea aria-label="Ghi chú tiến độ" placeholder="Ghi chú tiến độ" maxLength={1000} value={note} onChange={(event) => setNote(event.target.value)} />
      <Button size="sm" type="submit" variant="outline" disabled={busy || !note.trim()}>Thêm ghi chú</Button>
    </form>}
    {history.isPending && <Skeleton className="h-24" aria-label="Đang tải lịch sử" />}
    {history.isError && <LoadError error={history.error} onRetry={() => void history.refetch()} />}
    <ol className="space-y-3 text-sm">
      {entries.map((entry) => <li key={entry.entryId}>
        <p className="break-words"><strong className="font-medium">{entry.changedBy?.displayName ?? 'MeetMate'}</strong> {describe(entry, members)}</p>
        {entry.note && <p className="mt-1 rounded-md bg-muted/70 px-3 py-2 break-words whitespace-pre-line">{entry.note}</p>}
        <time dateTime={entry.changedAt} className="text-xs text-muted-foreground">{formatDateTime(entry.changedAt)}</time>
      </li>)}
    </ol>
  </Panel>
}
