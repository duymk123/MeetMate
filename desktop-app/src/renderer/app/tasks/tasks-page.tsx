import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { ListChecks, Plus, Search } from 'lucide-react'
import { useState } from 'react'
import { Link, useSearchParams } from 'react-router'
import { PageHeader } from '@/components/features/shell/page-header'
import { EmptyState, LoadError, Pager } from '@/components/features/shell/states'
import { TaskBoard } from '@/components/features/tasks/task-board'
import { TaskList } from '@/components/features/tasks/task-list'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Select } from '@/components/ui/select'
import { Skeleton } from '@/components/ui/skeleton'
import { Tabs, TabsList, TabsTrigger } from '@/components/ui/tabs'
import { useSession } from '@/hooks/use-api'
import { useDebounced } from '@/hooks/use-debounced'
import { useMembers } from '@/hooks/use-members'
import { taskKeys, tasksApi, type DueFilter, type Priority, type TaskDetail, type TaskFilter, type TaskStatus } from '@/lib/api/tasks'
import { teamsApi, type TeamSummary } from '@/lib/api/teams'
import { formatDateTime } from '@/lib/format'
import { BOARD_COLUMNS, TASK_STATUS_LABELS } from '@/lib/tasks/labels'
import { managesTasks } from '@/lib/teams/roles'

type Tab = 'mine' | 'team' | 'review'
const TABS: { value: Tab; label: string }[] = [
  { value: 'mine', label: 'Việc của tôi' }, { value: 'team', label: 'Việc của nhóm' }, { value: 'review', label: 'Chờ duyệt' },
]
const ACTIVE: TaskStatus[] = ['OPEN', 'IN_PROGRESS']
const MAX_BOARD_PAGES = 4

/** SCR-15 Công việc (UC-TASK-06): việc của tôi, việc của nhóm (danh sách hoặc Kanban), chờ duyệt. */
export function TasksPage() {
  const [params, setParams] = useSearchParams()
  const tab = TABS.find(({ value }) => value === params.get('tab'))?.value ?? 'mine'
  const teams = useQuery({ queryKey: ['teams', 'mine'], queryFn: teamsApi.list })
  const teamId = params.get('team') || teams.data?.[0]?.teamId || ''
  const change = (key: string, value: string) => setParams((current) => {
    const next = new URLSearchParams(current)
    next.set(key, value)
    return next
  }, { replace: true })
  return <section className="space-y-6">
    <PageHeader title="Công việc" description="Việc được giao từ các cuộc họp và việc nhóm tự thêm."
      actions={!!teams.data?.length && <Button asChild><Link to={'/tasks/new?team=' + encodeURIComponent(teamId)}><Plus aria-hidden />Thêm việc</Link></Button>} />
    <div className="flex flex-wrap items-center gap-3">
      <Tabs value={tab} onValueChange={(value) => change('tab', value)}>
        <TabsList aria-label="Nhóm công việc">{TABS.map((item) => <TabsTrigger key={item.value} value={item.value} className="px-3">{item.label}</TabsTrigger>)}</TabsList>
      </Tabs>
      {tab !== 'mine' && !!teams.data?.length && <Select aria-label="Nhóm" className="w-56" value={teamId} onChange={(event) => change('team', event.target.value)}>
        {teams.data.map((team) => <option key={team.teamId} value={team.teamId}>{team.name}</option>)}
      </Select>}
    </div>
    {tab === 'mine' ? <MyTasks /> : teams.isPending ? <Skeleton className="h-48" aria-label="Đang tải nhóm" />
      : teams.isError ? <LoadError error={teams.error} onRetry={() => void teams.refetch()} />
      : !teamId ? <EmptyState icon={ListChecks} title="Bạn chưa ở trong nhóm nào"><Button asChild><Link to="/teams">Mở danh sách nhóm</Link></Button></EmptyState>
      : tab === 'team' ? <TeamTasks key={teamId} teamId={teamId} team={teams.data.find((team) => team.teamId === teamId)} meetingId={params.get('meeting') ?? undefined} />
      : <PendingReview key={teamId} teamId={teamId} />}
  </section>
}

function MyTasks() {
  const [status, setStatus] = useState<'active' | 'DONE'>('active')
  const [due, setDue] = useState<DueFilter | ''>('')
  const [page, setPage] = useState(0)
  const filter = { status: status === 'active' ? ACTIVE : ['DONE' as const], due: due || undefined, page, size: 20 }
  const tasks = useQuery({ queryKey: taskKeys.mine(filter), queryFn: ({ signal }) => tasksApi.mine(filter, signal), placeholderData: keepPreviousData })
  return <div className="space-y-4">
    <div className="flex flex-wrap gap-3">
      <Select aria-label="Trạng thái" className="w-44" value={status} onChange={(event) => { setPage(0); setStatus(event.target.value as typeof status) }}>
        <option value="active">Chưa xong</option><option value="DONE">Đã xong</option>
      </Select>
      <DueSelect value={due} onChange={(value) => { setPage(0); setDue(value) }} />
    </div>
    {tasks.isPending ? <Skeleton className="h-48" aria-label="Đang tải công việc" /> : tasks.isError ? <LoadError error={tasks.error} onRetry={() => void tasks.refetch()} />
      : tasks.data.content.length === 0 ? <EmptyState icon={ListChecks} title={status === 'DONE' ? 'Chưa có việc nào đã xong' : due ? 'Không có việc khớp bộ lọc' : 'Bạn không có việc nào đang chờ'}>
        {status === 'active' && !due && <p>Khi được giao việc trong cuộc họp, việc sẽ hiện ở đây.</p>}</EmptyState>
      : <><TaskList tasks={tasks.data.content} show="team" /><Pager page={page} totalPages={tasks.data.page.totalPages} onChange={setPage} /></>}
  </div>
}

function DueSelect({ value, onChange }: { value: DueFilter | ''; onChange(value: DueFilter | ''): void }) {
  return <Select aria-label="Hạn" className="w-44" value={value} onChange={(event) => onChange(event.target.value as DueFilter | '')}>
    <option value="">Mọi hạn</option><option value="OVERDUE">Quá hạn</option><option value="NEXT_7_DAYS">Trong 7 ngày tới</option><option value="NONE">Chưa có hạn</option>
  </Select>
}

async function boardTasks(filter: TaskFilter, signal: AbortSignal) {
  const tasks = []
  for (let page = 0; page < MAX_BOARD_PAGES; page++) {
    const result = await tasksApi.team({ ...filter, page, size: 50 }, signal)
    tasks.push(...result.content)
    if (page + 1 >= result.page.totalPages) return { tasks, more: false }
  }
  return { tasks, more: true }
}

function TeamTasks({ teamId, team, meetingId }: { teamId: string; team?: TeamSummary; meetingId?: string }) {
  const userId = useSession().user?.userId ?? ''
  const members = useMembers(teamId)
  const [view, setView] = useState<'board' | 'list'>('board')
  const [status, setStatus] = useState<TaskStatus | ''>('')
  const [who, setWho] = useState('')
  const [due, setDue] = useState<DueFilter | ''>('')
  const [priority, setPriority] = useState<Priority | ''>('')
  const [text, setText] = useState('')
  const [page, setPage] = useState(0)
  const q = useDebounced(text.trim(), 300)
  const first = <T,>(set: (value: T) => void) => (value: T) => { setPage(0); set(value) }
  const filter: TaskFilter = {
    teamId, meetingId, q: q || undefined, due: due || undefined, priority: priority || undefined,
    assigneeId: who && who !== 'none' ? who : undefined, unassigned: who === 'none' || undefined,
  }
  const boardFilter: TaskFilter = { ...filter, status: [...BOARD_COLUMNS] }
  const listFilter: TaskFilter = { ...filter, status: status ? [status] : undefined, page, size: 20 }
  const board = useQuery({ queryKey: [...taskKeys.team(boardFilter), 'board'], queryFn: ({ signal }) => boardTasks(boardFilter, signal), enabled: view === 'board', placeholderData: keepPreviousData })
  const list = useQuery({ queryKey: taskKeys.team(listFilter), queryFn: ({ signal }) => tasksApi.team(listFilter, signal), enabled: view === 'list', placeholderData: keepPreviousData })
  const current = view === 'board' ? board : list
  const empty = view === 'board' ? board.data?.tasks.length === 0 : list.data?.content.length === 0
  return <div className="space-y-4">
    <div className="flex flex-wrap gap-3">
      <div role="group" aria-label="Cách xem" className="flex gap-1">
        <Button size="sm" className="h-9" variant={view === 'board' ? 'secondary' : 'ghost'} aria-pressed={view === 'board'} onClick={() => setView('board')}>Bảng</Button>
        <Button size="sm" className="h-9" variant={view === 'list' ? 'secondary' : 'ghost'} aria-pressed={view === 'list'} onClick={() => setView('list')}>Danh sách</Button>
      </div>
      <Select aria-label="Người phụ trách" className="w-44" value={who} onChange={(event) => first(setWho)(event.target.value)}>
        <option value="">Mọi người</option><option value="none">Chưa giao</option>
        {members.data?.map((member) => <option key={member.userId} value={member.userId}>{member.displayName}</option>)}
      </Select>
      <DueSelect value={due} onChange={first(setDue)} />
      <Select aria-label="Ưu tiên" className="w-36" value={priority} onChange={(event) => first(setPriority)(event.target.value as Priority | '')}>
        <option value="">Mọi ưu tiên</option><option value="HIGH">Cao</option><option value="MEDIUM">Vừa</option><option value="LOW">Thấp</option>
      </Select>
      {view === 'list' && <Select aria-label="Trạng thái" className="w-40" value={status} onChange={(event) => first(setStatus)(event.target.value as TaskStatus | '')}>
        <option value="">Mọi trạng thái</option>{([...BOARD_COLUMNS, 'CANCELLED'] as const).map((value) => <option key={value} value={value}>{TASK_STATUS_LABELS[value]}</option>)}
      </Select>}
      <div className="relative min-w-44 flex-1">
        <Search className="pointer-events-none absolute top-1/2 left-3 size-4 -translate-y-1/2 text-muted-foreground" aria-hidden />
        <Input type="search" aria-label="Tìm theo tên việc" placeholder="Tìm theo tên việc" maxLength={100} className="pl-9" value={text} onChange={(event) => { setPage(0); setText(event.target.value) }} />
      </div>
    </div>
    {meetingId && <p className="text-sm">Đang lọc theo một cuộc họp. <Link className="text-primary underline" to={'/tasks?tab=team&team=' + encodeURIComponent(teamId)}>Bỏ lọc</Link></p>}
    {current.isPending ? <Skeleton className="h-64" aria-label="Đang tải công việc" /> : current.isError ? <LoadError error={current.error} onRetry={() => void current.refetch()} />
      : empty ? <EmptyState icon={ListChecks} title="Không có việc nào khớp"><p>Đổi bộ lọc, hoặc thêm việc mới cho nhóm.</p></EmptyState>
      : view === 'board' && board.data ? <><TaskBoard tasks={board.data.tasks} userId={userId} manager={managesTasks(team?.myRole)} />
        {board.data.more && <p className="text-sm text-muted-foreground">Bảng chỉ hiện 200 việc đầu. Lọc thêm hoặc chuyển sang danh sách để xem hết.</p>}</>
      : list.data && <><TaskList tasks={list.data.content} show="assignee" /><Pager page={page} totalPages={list.data.page.totalPages} onChange={setPage} /></>}
  </div>
}

/** Việc SUGGESTED gom theo cuộc họp (UC-TASK-06 A3). */
function PendingReview({ teamId }: { teamId: string }) {
  const scope = { teamId }
  const suggestions = useQuery({ queryKey: taskKeys.suggestions(scope), queryFn: ({ signal }) => tasksApi.suggestions(scope, signal) })
  if (suggestions.isPending) return <Skeleton className="h-48" aria-label="Đang tải việc chờ duyệt" />
  if (suggestions.isError) return <LoadError error={suggestions.error} onRetry={() => void suggestions.refetch()} />
  const groups = new Map<string, TaskDetail[]>()
  for (const task of suggestions.data.items) {
    const id = task.source?.meetingId ?? task.meetingId
    if (id && task.status === 'SUGGESTED') groups.set(id, [...(groups.get(id) ?? []), task])
  }
  if (groups.size === 0) return <EmptyState icon={ListChecks} title="Không có việc nào chờ bạn duyệt"><p>Sau mỗi cuộc họp bạn chủ trì, việc AI tìm được sẽ nằm ở đây.</p></EmptyState>
  return <ul className="divide-y rounded-lg border bg-card">
    {[...groups].map(([id, tasks]) => <li key={id} className="flex flex-wrap items-center gap-4 px-5 py-4">
      <div className="mr-auto min-w-0">
        <p className="font-medium">{tasks[0]!.source?.meetingTitle ?? tasks[0]!.meetingTitle ?? 'Cuộc họp'}</p>
        <p className="text-sm text-muted-foreground">{tasks.length} việc chờ duyệt{tasks[0]!.source?.meetingDate && ', họp lúc ' + formatDateTime(tasks[0]!.source.meetingDate)}</p>
      </div>
      <Button asChild size="sm"><Link to={'/meetings/' + encodeURIComponent(id) + '/task-suggestions'}>Duyệt</Link></Button>
    </li>)}
  </ul>
}
