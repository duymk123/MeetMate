import { useQuery, useQueryClient } from '@tanstack/react-query'
import { cn } from 'cn'
import { Check, CheckCheck, ListChecks, Pencil, Plus, Quote, X } from 'lucide-react'
import { useState } from 'react'
import { Link, useParams } from 'react-router'
import { toast } from 'sonner'
import { PageHeader } from '@/components/features/shell/page-header'
import { EmptyState, LoadError } from '@/components/features/shell/states'
import { DueText, PriorityBadge } from '@/components/features/tasks/task-badges'
import { TaskForm } from '@/components/features/tasks/task-form'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/skeleton'
import { useAction } from '@/hooks/use-api'
import { useMeeting } from '@/hooks/use-meeting'
import { useMembers } from '@/hooks/use-members'
import type { TeamMember } from '@/lib/api/team-members'
import { taskErrors, taskKeys, tasksApi, type ReviewDecision, type TaskDetail, type TaskInput } from '@/lib/api/tasks'
import { formatOffset, formatPercent } from '@/lib/format'

type Choice = { action: 'ACCEPT' | 'REJECT'; edits?: Required<TaskInput> }
const BATCH = 30

const failureText = (code?: string | null) => {
  const message = (taskErrors as Record<string, string>)[code ?? '']
  return code === 'INVALID_STATE' ? 'Việc này đã được người khác duyệt.' : message ?? 'Chưa lưu được việc này. Hãy thử lại.'
}

/** SCR-14 Duyệt công việc gợi ý (UC-TASK-02). */
export function TaskSuggestionsPage() {
  const { meetingId = '' } = useParams()
  const meeting = useMeeting(meetingId).data
  const scope = { meetingId }
  const suggestions = useQuery({ queryKey: taskKeys.suggestions(scope), queryFn: ({ signal }) => tasksApi.suggestions(scope, signal) })
  const items = (suggestions.data?.items ?? []).filter((task) => task.status === 'SUGGESTED')
  const teamId = meeting?.teamId ?? items[0]?.teamId
  const members = useMembers(teamId)
  const title = meeting?.title ?? items[0]?.source?.meetingTitle
  const path = '/meetings/' + encodeURIComponent(meetingId)
  return <section className="mx-auto max-w-4xl space-y-6">
    <PageHeader title="Duyệt công việc AI gợi ý" back={{ to: path + '/minutes', label: 'Biên bản' }}
      description={title && <>Từ cuộc họp {title}. Việc chỉ được giao sau khi bạn chấp nhận.</>}
      actions={teamId && <Button asChild variant="outline"><Link to={'/tasks/new?team=' + encodeURIComponent(teamId) + '&meeting=' + encodeURIComponent(meetingId)}><Plus aria-hidden />Thêm việc AI bỏ sót</Link></Button>} />
    {suggestions.isPending && <Skeleton className="h-64" aria-label="Đang tải việc gợi ý" />}
    {suggestions.isError && <LoadError error={suggestions.error} onRetry={() => void suggestions.refetch()} />}
    {suggestions.isSuccess && (items.length === 0
      ? <EmptyState icon={ListChecks} title="Không còn việc nào chờ duyệt">
        <p>Việc đã chấp nhận nằm trong danh sách công việc của nhóm.</p>
        <Button asChild variant="outline"><Link to={'/tasks?tab=team' + (teamId ? '&team=' + encodeURIComponent(teamId) : '')}>Xem việc của nhóm</Link></Button>
      </EmptyState>
      : <ReviewList items={items} members={members.data ?? []} meetingId={meetingId} />)}
  </section>
}

function ReviewList({ items, members, meetingId }: { items: TaskDetail[]; members: TeamMember[]; meetingId: string }) {
  const client = useQueryClient()
  const { busy, run } = useAction()
  const [choices, setChoices] = useState<Record<string, Choice>>({})
  const [failures, setFailures] = useState<Record<string, string>>({})
  const [editing, edit] = useState<string | null>(null)
  const chosen = items.filter((task) => choices[task.taskId])
  const choose = (id: string, choice: Choice | null) => setChoices((current) => {
    const next = { ...current }
    if (choice) next[id] = choice
    else delete next[id]
    return next
  })
  const acceptRest = () => setChoices((current) => ({
    ...Object.fromEntries(items.map((task) => [task.taskId, { action: 'ACCEPT' } satisfies Choice])), ...current,
  }))
  const save = () => run(async () => {
    const decisions = chosen.map((task): ReviewDecision => ({ taskId: task.taskId, version: task.version, ...choices[task.taskId]! }))
    const failed: Record<string, string> = {}
    let accepted = 0
    let rejected = 0
    try {
      for (let at = 0; at < decisions.length; at += BATCH) {
        const { results } = await tasksApi.review(decisions.slice(at, at + BATCH))
        for (const result of results) {
          if (result.outcome === 'FAILED') failed[result.taskId] = failureText(result.errorCode)
          else if (result.outcome === 'ACCEPTED') accepted++
          else rejected++
        }
      }
      setChoices({})
    } finally {
      setFailures(failed)
      await client.invalidateQueries({ queryKey: taskKeys.all })
    }
    const summary = [accepted && `đã chấp nhận ${accepted} việc`, rejected && `loại ${rejected} việc`].filter(Boolean).join(', ')
    if (summary) toast.success(summary.charAt(0).toUpperCase() + summary.slice(1) + '.')
    if (Object.keys(failed).length) toast.error(Object.keys(failed).length + ' việc chưa lưu được, xem lý do ở từng việc.')
  })

  return <div className="space-y-4">
    <ul className="space-y-4">
      {items.map((task) => {
        const choice = choices[task.taskId]
        const shown = choice?.edits ? { ...task, ...choice.edits, assignee: members.find((member) => member.userId === choice.edits!.assigneeId) ?? null } : task
        const source = task.source
        const segment = source?.segmentIds[0]
        return <li key={task.taskId} className={cn('space-y-4 rounded-lg border bg-card p-5',
          choice?.action === 'ACCEPT' && 'border-success', choice?.action === 'REJECT' && 'bg-muted/60')}>
          {editing === task.taskId ? <TaskForm defaults={shown} members={members} busy={busy} submitLabel="Chấp nhận với nội dung này"
            onSubmit={(edits) => { choose(task.taskId, { action: 'ACCEPT', edits }); edit(null) }} onCancel={() => edit(null)} /> : <>
            <div className="space-y-1.5">
              <div className="flex flex-wrap items-center gap-2">
                <h2 className={cn('font-semibold', choice?.action === 'REJECT' && 'line-through')}>{shown.title}</h2>
                <PriorityBadge priority={shown.priority} />
              </div>
              {shown.description && <p className="text-sm whitespace-pre-line">{shown.description}</p>}
              <p className="flex flex-wrap items-center gap-x-4 gap-y-1 text-sm">
                <span>{shown.assignee ? shown.assignee.displayName
                  : <span className="text-warning">Chưa rõ người phụ trách{source?.suggestedAssigneeName && ` (trong họp nhắc tới "${source.suggestedAssigneeName}")`}</span>}</span>
                <DueText dueAt={shown.dueAt} overdue={false} />
                {!choice?.edits && source?.originalDueText && <span className="text-muted-foreground">nguyên văn "{source.originalDueText}"</span>}
              </p>
            </div>
            {source?.quote && <blockquote className="flex gap-3 rounded-md bg-muted/70 p-3 text-sm">
              <Quote className="mt-0.5 size-4 shrink-0 text-primary" aria-hidden />
              <div className="space-y-1">
                <p>{source.quote}</p>
                <p className="flex flex-wrap gap-x-3 text-muted-foreground">
                  {source.speakerName && <span>{source.speakerName}</span>}
                  {source.startMs != null && <span className="tabular-nums">{formatOffset(source.startMs)}</span>}
                  {source.confidence != null && <span>độ tin cậy {formatPercent(source.confidence)}</span>}
                  {segment && <Link className="text-primary underline" to={'/meetings/' + encodeURIComponent(meetingId) + '?segmentId=' + encodeURIComponent(segment)}>Nghe lại đoạn này</Link>}
                </p>
              </div>
            </blockquote>}
            {failures[task.taskId] && <p role="alert" className="text-sm text-destructive">{failures[task.taskId]}</p>}
            <div role="group" aria-label={'Quyết định cho việc ' + task.title} className="flex flex-wrap gap-2">
              <Button size="sm" disabled={busy} variant={choice?.action === 'ACCEPT' ? 'default' : 'outline'} aria-pressed={choice?.action === 'ACCEPT'}
                onClick={() => choose(task.taskId, choice?.action === 'ACCEPT' ? null : { action: 'ACCEPT' })}><Check aria-hidden />Chấp nhận</Button>
              <Button size="sm" disabled={busy} variant="outline" onClick={() => edit(task.taskId)}><Pencil aria-hidden />Sửa rồi chấp nhận</Button>
              <Button size="sm" disabled={busy} variant={choice?.action === 'REJECT' ? 'destructive' : 'ghost'} aria-pressed={choice?.action === 'REJECT'}
                onClick={() => choose(task.taskId, choice?.action === 'REJECT' ? null : { action: 'REJECT' })}><X aria-hidden />Loại bỏ</Button>
            </div>
          </>}
        </li>
      })}
    </ul>
    <div className="sticky bottom-0 flex flex-wrap items-center gap-3 rounded-lg border bg-card p-4">
      <p role="status" className="mr-auto text-sm">Đã chọn {chosen.length} trên {items.length} việc</p>
      <Button variant="outline" disabled={busy || chosen.length === items.length} onClick={acceptRest}><CheckCheck aria-hidden />Chấp nhận tất cả</Button>
      <Button disabled={busy || chosen.length === 0 || editing !== null} onClick={() => void save()}>{busy ? 'Đang lưu…' : 'Lưu các lựa chọn'}</Button>
    </div>
  </div>
}
