import { useQuery, useQueryClient } from '@tanstack/react-query'
import { Download, History, ListChecks, LockOpen, Pencil, RefreshCw, Send, Sparkles } from 'lucide-react'
import { useEffect, useRef, useState } from 'react'
import { Link, useLocation, useParams } from 'react-router'
import { toast } from 'sonner'
import { MinutesDocument } from '@/components/features/minutes/minutes-document'
import { MinutesEditor } from '@/components/features/minutes/minutes-editor'
import { ConfirmDialog } from '@/components/features/shell/confirm-dialog'
import { PageHeader, Panel } from '@/components/features/shell/page-header'
import { EmptyState, LoadError } from '@/components/features/shell/states'
import { TaskStatusBadge } from '@/components/features/tasks/task-badges'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuTrigger } from '@/components/ui/dropdown-menu'
import { Skeleton } from '@/components/ui/skeleton'
import { useAction } from '@/hooks/use-api'
import { useMeeting } from '@/hooks/use-meeting'
import type { MeetingDetail } from '@/lib/api/meetings'
import { minutesApi, minutesKeys, type ExportFormat, type MinutesView } from '@/lib/api/minutes'
import { taskKeys, tasksApi } from '@/lib/api/tasks'
import { fileBridge } from '@/lib/desktop'
import { formatDateTime } from '@/lib/format'
import { FAILURE_REASONS, PROCESSING_LABELS } from '@/lib/meeting/labels'
import { minutesDrafts } from '@/lib/minutes/draft'
import { SAVE_TYPES, type SaveFileParams } from '@shared/ipc-schemas'

const FORMATS: { value: ExportFormat; label: string }[] = [
  { value: 'docx', label: 'Word (.docx)' }, { value: 'pdf', label: 'PDF (.pdf)' }, { value: 'md', label: 'Markdown (.md)' },
]
const MEETINGS = { to: '/meetings?tab=ended', label: 'Cuộc họp' }
const isRunning = (view?: MinutesView) => !!view && !['COMPLETED', 'FAILED'].includes(view.processing.status)

/** SCR-13 Biên bản (UC-SUM-02 đến UC-SUM-06). Người không được mời chỉ thấy bản đã phát hành. */
export function MinutesPage() {
  const { meetingId = '' } = useParams()
  // Màn hình mở biên bản gửi kèm đường quay lại; mở từ thông báo, công việc thì về danh sách cuộc họp.
  const { back = MEETINGS } = (useLocation().state ?? {}) as { back?: typeof MEETINGS }
  // Người không được mời nhận 404 ở đây; phần chi tiết cuộc họp khi đó không hiện.
  const meeting = useMeeting(meetingId).data
  const view = useQuery({
    queryKey: minutesKeys.view(meetingId),
    queryFn: ({ signal }) => minutesApi.view(meetingId, signal),
    // Job báo xong trên một topic, biên bản tới trên topic khác, nên "xong" mà chưa có biên bản thì vẫn chờ tiếp.
    refetchInterval: ({ state: { data, error } }) => !error && data && (isRunning(data) || (data.processing.status === 'COMPLETED' && !data.minutes)) ? 8000 : false,
  })
  useLateMinutes(meetingId, isRunning(view.data))
  const [editing, setEditing] = useState(() => minutesDrafts.get(meetingId) !== undefined)
  const [version, setVersion] = useState<number | null>(null)
  if (view.isPending) return <Skeleton className="h-96" aria-label="Đang tải biên bản" />
  if (view.isError) return <LoadError error={view.error} onRetry={() => void view.refetch()} />
  const data = view.data
  if (meeting && meeting.status !== 'ENDED') return <section className="space-y-6">
    <PageHeader title={meeting.title} back={{ to: '/meetings/' + encodeURIComponent(meetingId), label: 'Cuộc họp' }} />
    <EmptyState icon={Sparkles} title="Chưa có biên bản"><p>AI tạo biên bản sau khi cuộc họp kết thúc.</p></EmptyState>
  </section>
  const host = meeting?.myRole === 'HOST'
  const canEdit = host && data.canEdit === true
  return <section className="mx-auto max-w-6xl space-y-6">
    <PageHeader
      title={meeting ? meeting.title : 'Biên bản cuộc họp'}
      back={back}
      badges={data.status && <>
        <Badge variant={data.status === 'PUBLISHED' ? 'success' : 'warning'}>{data.status === 'PUBLISHED' ? 'Đã phát hành' : 'Bản nháp'}</Badge>
        {data.minutes?.aiGenerated && <Badge variant="info"><Sparkles aria-hidden />Do AI tạo</Badge>}
      </>}
      description={<>{meeting && <>{meeting.teamName}{meeting.startedAt && ', họp lúc ' + formatDateTime(meeting.startedAt)}. </>}
        {data.publishedAt && <>Phát hành {formatDateTime(data.publishedAt)}{data.publishedBy?.displayName && ' bởi ' + data.publishedBy.displayName}.</>}</>}
      actions={!editing && <Actions view={data} meeting={meeting} shown={version} onEdit={() => { setVersion(null); setEditing(true) }} />} />
    {editing && canEdit
      ? <MinutesEditor key={meetingId} meetingId={meetingId} current={data.minutes ?? null} onDone={() => setEditing(false)} />
      : <div className="grid items-start gap-8 lg:grid-cols-[minmax(0,1fr)_18rem]">
        <div className="min-w-0 space-y-6">
          <ProcessingNotice view={data} host={host} />
          {host && data.status === 'PUBLISHED' && (data.latestVersionNumber ?? 0) > (data.publishedVersionNumber ?? 0) &&
            <p role="status" className="rounded-lg bg-warning/12 p-4 text-sm">Phiên bản {data.latestVersionNumber} mới hơn bản đã phát hành. Bấm "Mở lại để sửa" rồi phát hành lại để cả nhóm thấy.</p>}
          <Body view={data} version={version} onLatest={() => setVersion(null)} invited={!!meeting} canEdit={canEdit} />
        </div>
        {meeting && <aside className="space-y-5">
          <MeetingTasks meeting={meeting} />
          <Versions meetingId={meetingId} latest={data.latestVersionNumber ?? null} shown={version} onSelect={setVersion} />
        </aside>}
      </div>}
  </section>
}

/** Tạo lại xong thì phiên bản mới có thể tới sau trạng thái vài giây: tải lại thêm vài lần, không để bản cũ đứng yên. */
function useLateMinutes(meetingId: string, running: boolean) {
  const client = useQueryClient()
  const wasRunning = useRef(false)
  useEffect(() => {
    if (running) wasRunning.current = true
    if (running || !wasRunning.current) return
    wasRunning.current = false
    const timers = [1500, 5000, 12000].map((delay) => setTimeout(() => void client.invalidateQueries({ queryKey: minutesKeys.all(meetingId) }), delay))
    return () => timers.forEach(clearTimeout)
  }, [client, meetingId, running])
}

function ProcessingNotice({ view, host }: { view: MinutesView; host: boolean }) {
  const { status, failureReason } = view.processing
  if (status === 'COMPLETED') return null
  if (status === 'FAILED') return <p role="status" className="rounded-lg bg-warning/12 p-4 text-sm">
    {FAILURE_REASONS[failureReason ?? ''] ?? 'AI chưa xử lý xong cuộc họp này.'}{host && ' Bạn có thể bấm "Tạo lại bằng AI".'}
  </p>
  const steps = ['TRANSCRIBING', 'SUMMARIZING', 'EXTRACTING'] as const
  const at = steps.findIndex((step) => step === status)
  return <div role="status" className="space-y-3 rounded-lg border bg-card p-5">
    <p className="font-medium">{PROCESSING_LABELS[status]}…</p>
    <ol className="grid grid-cols-3 gap-2 text-sm">
      {steps.map((step, index) => <li key={step} className="space-y-1.5" aria-current={index === at ? 'step' : undefined}>
        <span aria-hidden className={'block h-1.5 rounded-full ' + (index <= at ? 'bg-primary' : 'bg-muted')} />
        <span className={index === at ? 'font-medium' : 'text-muted-foreground'}>{['Phiên âm', 'Tóm tắt', 'Tìm công việc'][index]}</span>
      </li>)}
    </ol>
    <p className="text-sm text-muted-foreground">Trang này tự cập nhật. Bạn có thể làm việc khác, MeetMate sẽ báo khi xong.</p>
  </div>
}

function Body({ view, version, onLatest, invited, canEdit }: {
  view: MinutesView; version: number | null; onLatest(): void; invited: boolean; canEdit: boolean
}) {
  const old = useQuery({
    queryKey: minutesKeys.version(view.meetingId, version ?? 0),
    queryFn: ({ signal }) => minutesApi.version(view.meetingId, version!, signal),
    enabled: version !== null,
  })
  const evidence = !invited ? 'none' : view.transcriptAvailable === false ? 'expired' : 'links'
  if (version !== null) return <>
    <p role="status" className="flex flex-wrap items-center gap-3 rounded-lg bg-primary/10 p-4 text-sm">
      <span className="mr-auto">Bạn đang xem phiên bản {version}.</span>
      <Button size="sm" variant="outline" onClick={onLatest}>Về bản mới nhất</Button>
    </p>
    {old.isPending ? <Skeleton className="h-64" aria-label="Đang tải phiên bản" />
      : old.isError ? <LoadError error={old.error} onRetry={() => void old.refetch()} />
      : <MinutesDocument meetingId={view.meetingId} content={old.data.content} evidence={evidence} />}
  </>
  if (view.minutes) return <MinutesDocument meetingId={view.meetingId} content={view.minutes.content} evidence={evidence} />
  if (canEdit) return <EmptyState icon={Pencil} title="Biên bản đang trống"><p>Bấm "Sửa" để tự viết biên bản cho cuộc họp này.</p></EmptyState>
  return isRunning(view) ? null : <EmptyState icon={Sparkles} title="Chưa có biên bản"><p>Biên bản sẽ hiện ở đây khi sẵn sàng.</p></EmptyState>
}

function Actions({ view, meeting, shown, onEdit }: {
  view: MinutesView; meeting?: MeetingDetail; shown: number | null; onEdit(): void
}) {
  const id = view.meetingId
  const client = useQueryClient()
  const { busy, run } = useAction()
  const [asking, ask] = useState<'publish' | 'regenerate' | null>(null)
  const [pending, setPending] = useState(0)
  // Chưa có biên bản nào thì lần đầu chưa kịp tìm công việc (UC-SUM-04 bước 1).
  const [choice, setReextract] = useState<boolean | null>(null)
  const reextract = choice ?? !view.minutes
  const host = meeting?.myRole === 'HOST'
  const canEdit = host && view.canEdit === true
  const store = (saved: MinutesView) => {
    client.setQueryData(minutesKeys.view(id), saved)
    void client.invalidateQueries({ queryKey: minutesKeys.versions(id) })
    void client.invalidateQueries({ queryKey: ['meetings', 'list'] })
  }
  const refreshOnError = async <T,>(action: () => Promise<T>): Promise<T> => {
    try {
      return await action()
    } catch (error) {
      void client.invalidateQueries({ queryKey: minutesKeys.all(id) })
      throw error
    }
  }
  const openPublish = () => run(async () => {
    // task-service lỗi thì bỏ qua cảnh báo, vẫn cho phát hành (UC-SUM-05 E4).
    const suggestions = await tasksApi.suggestions({ meetingId: id }).catch(() => null)
    setPending(suggestions?.pendingCount ?? 0)
    ask('publish')
  })
  const publish = () => run(() => refreshOnError(() => minutesApi.publish(id, view.latestVersionNumber ?? 0)), (saved) => {
    store(saved)
    ask(null)
    toast.success('Đã phát hành biên bản cho cả nhóm.')
  })
  const reopen = () => run(() => refreshOnError(() => minutesApi.reopen(id)), (saved) => { store(saved); onEdit() })
  const regenerate = () => run(() => refreshOnError(() => minutesApi.regenerate(id, reextract)), (processing) => {
    client.setQueryData<MinutesView>(minutesKeys.view(id), { ...view, processing, regenerateRemaining: Math.max(0, (view.regenerateRemaining ?? 1) - 1) })
    ask(null)
    toast.success('AI đang tạo lại biên bản.')
  })
  const exportAs = (format: ExportFormat) => run(async () => {
    const file = await minutesApi.export(id, format, shown ?? view.minutes?.versionNumber)
    const mimeType = (Object.keys(SAVE_TYPES) as SaveFileParams['mimeType'][]).find((type) => SAVE_TYPES[type] === format)!
    const result = await fileBridge().save({ suggestedName: file.name, mimeType, bytes: await file.blob.arrayBuffer() })
    if (!result.ok) throw new Error('Không ghi được file. Hãy chọn thư mục khác rồi thử lại.')
    if (result.value.saved) toast.success('Đã lưu biên bản vào máy.')
  })
  const done = view.processing.status === 'COMPLETED' || view.processing.status === 'FAILED'
  const remaining = view.regenerateRemaining ?? 0

  return <>
    {view.minutes && <DropdownMenu>
      <DropdownMenuTrigger asChild><Button variant="outline" disabled={busy}><Download aria-hidden />Xuất</Button></DropdownMenuTrigger>
      <DropdownMenuContent align="start">
        {FORMATS.map((format) => <DropdownMenuItem key={format.value} onSelect={() => void exportAs(format.value)}>{format.label}</DropdownMenuItem>)}
      </DropdownMenuContent>
    </DropdownMenu>}
    {host && done && <Button variant="outline" disabled={busy || remaining === 0 || view.transcriptAvailable === false} onClick={() => ask('regenerate')}
      title={remaining === 0 ? 'Đã dùng hết 5 lần tạo lại' : view.transcriptAvailable === false ? 'Phiên âm đã hết thời gian lưu' : undefined}>
      <RefreshCw aria-hidden />Tạo lại bằng AI</Button>}
    {host && view.status === 'PUBLISHED' && <Button variant="outline" disabled={busy} onClick={() => void reopen()}><LockOpen aria-hidden />Mở lại để sửa</Button>}
    {canEdit && <Button variant="outline" disabled={busy} onClick={onEdit}><Pencil aria-hidden />Sửa</Button>}
    {canEdit && view.minutes && <Button disabled={busy} onClick={() => void openPublish()}><Send aria-hidden />Phát hành</Button>}
    <ConfirmDialog open={asking === 'publish'} title="Phát hành biên bản?" confirmLabel="Phát hành" busy={busy}
      description="Mọi thành viên nhóm nhận thông báo và email, kể cả người không dự họp."
      onConfirm={() => void publish()} onClose={() => ask(null)}>
      {pending > 0 && <div className="space-y-2 rounded-md bg-warning/12 p-3 text-sm">
        <p>Còn {pending} việc chưa duyệt, việc chưa duyệt sẽ không được giao.</p>
        <Button asChild size="sm" variant="outline"><Link to={'/meetings/' + encodeURIComponent(id) + '/task-suggestions'}>Duyệt việc trước</Link></Button>
      </div>}
    </ConfirmDialog>
    <ConfirmDialog open={asking === 'regenerate'} title="Tạo lại biên bản bằng AI?" confirmLabel="Tạo lại" busy={busy}
      description={`AI đọc lại phiên âm, gồm các câu và tên người nói đã sửa, rồi tạo phiên bản mới. Phiên bản cũ vẫn xem lại được. Còn ${remaining} lần.`}
      onConfirm={() => void regenerate()} onClose={() => ask(null)}>
      <label className="flex items-start gap-3 text-sm">
        <input type="checkbox" className="mt-0.5 size-4 accent-primary" checked={reextract} onChange={(event) => setReextract(event.target.checked)} />
        <span>Tìm lại công việc<span className="block text-muted-foreground">Thay các việc chưa duyệt bằng danh sách mới. Việc đã duyệt hoặc đã loại giữ nguyên.</span></span>
      </label>
    </ConfirmDialog>
  </>
}

/** Phần "Công việc" lấy từ task-service (UC-SUM-02 bước 4). */
function MeetingTasks({ meeting }: { meeting: MeetingDetail }) {
  const filter = { teamId: meeting.teamId, meetingId: meeting.meetingId, size: 50 }
  const tasks = useQuery({ queryKey: taskKeys.team(filter), queryFn: ({ signal }) => tasksApi.team(filter, signal) })
  return <Panel title="Công việc" actions={meeting.myRole === 'HOST' && <Button asChild size="sm" variant="outline">
    <Link to={'/meetings/' + encodeURIComponent(meeting.meetingId) + '/task-suggestions'}><ListChecks aria-hidden />Duyệt gợi ý</Link></Button>}>
    {tasks.isPending && <Skeleton className="h-16" aria-label="Đang tải công việc" />}
    {tasks.isError && <LoadError error={tasks.error} onRetry={() => void tasks.refetch()} />}
    {tasks.data?.content.length === 0 && <p className="text-sm text-muted-foreground">Chưa có việc nào được giao từ cuộc họp này.</p>}
    {!!tasks.data?.content.length && <ul className="space-y-3">
      {tasks.data.content.map((task) => <li key={task.taskId} className="space-y-1 text-sm">
        <Link to={'/tasks/' + encodeURIComponent(task.taskId)} className="block font-medium hover:text-primary hover:underline">{task.title}</Link>
        <span className="flex flex-wrap items-center gap-2 text-muted-foreground"><TaskStatusBadge status={task.status} />{task.assignee?.displayName ?? 'Chưa giao'}</span>
      </li>)}
    </ul>}
  </Panel>
}

/** Lịch sử phiên bản (UC-SUM-02 A1). */
function Versions({ meetingId, latest, shown, onSelect }: {
  meetingId: string; latest: number | null; shown: number | null; onSelect(version: number | null): void
}) {
  const versions = useQuery({
    queryKey: minutesKeys.versions(meetingId), queryFn: ({ signal }) => minutesApi.versions(meetingId, signal), enabled: latest !== null,
  })
  if (latest === null) return null
  return <Panel title="Các phiên bản">
    {versions.isPending && <Skeleton className="h-16" aria-label="Đang tải phiên bản" />}
    {versions.isError && <LoadError error={versions.error} onRetry={() => void versions.refetch()} />}
    <ul className="space-y-1">
      {versions.data?.map((item) => {
        const active = (shown ?? latest) === item.versionNumber
        return <li key={item.versionNumber}>
          <button type="button" aria-pressed={active} onClick={() => onSelect(item.versionNumber === latest ? null : item.versionNumber)}
            className="flex w-full items-start gap-2.5 rounded-md px-2 py-2 text-left text-sm outline-none hover:bg-accent focus-visible:ring-[3px] focus-visible:ring-ring/50 aria-pressed:bg-accent">
            <History className="mt-0.5 size-4 shrink-0 text-muted-foreground" aria-hidden />
            <span><span className="font-medium">Phiên bản {item.versionNumber}</span>{item.published && <span className="text-success">, đang phát hành</span>}
              <span className="block text-muted-foreground">{item.source === 'AI' ? 'AI' : item.createdBy?.displayName ?? 'Chủ trì'}, {formatDateTime(item.createdAt)}</span></span>
          </button>
        </li>
      })}
    </ul>
  </Panel>
}
