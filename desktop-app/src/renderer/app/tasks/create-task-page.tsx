import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useRef } from 'react'
import { useNavigate, useSearchParams } from 'react-router'
import { toast } from 'sonner'
import { Field } from '@/components/features/shell/field'
import { PageHeader, Panel } from '@/components/features/shell/page-header'
import { LoadError } from '@/components/features/shell/states'
import { TaskForm } from '@/components/features/tasks/task-form'
import { Select } from '@/components/ui/select'
import { Skeleton } from '@/components/ui/skeleton'
import { useAction } from '@/hooks/use-api'
import { useMembers } from '@/hooks/use-members'
import { taskKeys, tasksApi, type TaskInput } from '@/lib/api/tasks'
import { teamsApi } from '@/lib/api/teams'

/** SCR-15 Tạo công việc (UC-TASK-03). `?meeting=` khi thêm việc AI bỏ sót từ SCR-14. */
export function CreateTaskPage() {
  const [params, setParams] = useSearchParams()
  const navigate = useNavigate()
  const client = useQueryClient()
  const { busy, run } = useAction()
  const attempt = useRef<{ payload: string; key: string } | null>(null)
  const teams = useQuery({ queryKey: ['teams', 'mine'], queryFn: teamsApi.list })
  const teamId = params.get('team') || teams.data?.[0]?.teamId || ''
  const meetingId = params.get('meeting') ?? undefined
  const members = useMembers(teamId)
  const back = meetingId ? { to: '/meetings/' + encodeURIComponent(meetingId) + '/task-suggestions', label: 'Duyệt công việc' } : { to: '/tasks', label: 'Công việc' }

  const create = (input: TaskInput) => run(async () => {
    const body = { ...input, teamId, ...(meetingId ? { meetingId } : {}) }
    const payload = JSON.stringify(body)
    if (attempt.current?.payload !== payload) attempt.current = { payload, key: crypto.randomUUID() }
    const task = await tasksApi.create(body, attempt.current.key)
    client.setQueryData(taskKeys.detail(task.taskId), task)
    void client.invalidateQueries({ queryKey: taskKeys.all })
    toast.success('Đã tạo việc.')
    void navigate('/tasks/' + encodeURIComponent(task.taskId), { replace: true })
  })
  return <section className="mx-auto max-w-3xl space-y-6">
    <PageHeader title="Thêm việc" back={back} description={meetingId && 'Việc này sẽ được gắn với cuộc họp bạn đang duyệt.'} />
    <Panel>
      {!meetingId && !!teams.data?.length && <Field id="task-team" label="Nhóm">
        <Select id="task-team" value={teamId} onChange={(event) => setParams({ team: event.target.value }, { replace: true })}>
          {teams.data.map((team) => <option key={team.teamId} value={team.teamId}>{team.name}</option>)}
        </Select>
      </Field>}
      {members.isError ? <LoadError error={members.error} onRetry={() => void members.refetch()} />
        : members.isPending ? <Skeleton className="h-64" aria-label="Đang tải thành viên" />
        : <TaskForm key={teamId} members={members.data} busy={busy} submitLabel="Tạo" onSubmit={(input) => void create(input)} onCancel={() => void navigate(back.to)} />}
    </Panel>
  </section>
}
