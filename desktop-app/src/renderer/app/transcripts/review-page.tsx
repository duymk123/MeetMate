import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useEffect, useRef, useState } from 'react'
import { Link, useParams, useSearchParams } from 'react-router'
import { Bookmark, Copy, Focus, ListChecks, MessageCircleQuestion, NotebookText, Pause, Play } from 'lucide-react'
import { toast } from 'sonner'
import { MeetingOverview } from '@/components/features/meeting/meeting-overview'
import { PageHeader } from '@/components/features/shell/page-header'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/skeleton'
import { ApiError } from '@/lib/api/errors'
import { reviewApi, searchApi, transcriptPage, type RestLine, type Processing } from '@/lib/api/transcripts'
import { formatDateTime, formatOffset as clock } from '@/lib/format'
import { Highlight, SearchBox } from './search'
import { TranscriptEditor, type EditTarget } from './transcript-editor'

async function loadReview(id: string, signal: AbortSignal) {
  const meeting = await reviewApi.meeting(id, signal)
  if (meeting.status !== 'ENDED') return { meeting, data: null }
  const [bookmarks, labels, first] = await Promise.all([
    reviewApi.bookmarks(id, signal), reviewApi.speakers(id, signal), transcriptPage(id, 0, signal),
  ])
  const lines = [...first.segments]
  let page = first
  let from = 0
  while (page.hasMore) {
    if (page.nextFromMs == null || page.nextFromMs <= from) throw new Error('Mốc phân trang không hợp lệ')
    from = page.nextFromMs
    page = await transcriptPage(id, from, signal)
    lines.push(...page.segments)
  }
  const names = new Map(labels.filter(l => l.displayName).map(l => ['label:' + l.label, l.displayName]))
  const speakers = new Map<string, string>()
  for (const line of lines) {
    const key = line.speaker.speakerKey
    speakers.set(key, names.get(key) ?? line.speaker.displayName)
  }
  const marks = [
    ...bookmarks.map(b => ({ id: b.bookmarkId, at: b.offsetMs, label: b.note || 'Đánh dấu', icon: Bookmark })),
    ...(meeting.pauses ?? []).map(p => ({
      id: 'pause-' + p.pausedAtMs, at: p.pausedAtMs, icon: Pause,
      label: p.resumedAtMs == null ? 'Tạm dừng' : 'Tạm dừng đến ' + clock(p.resumedAtMs),
    })),
  ]
  const canEdit = meeting.myRole === 'HOST' && meeting.myStatus !== 'REMOVED'
  const people = (meeting.invitees ?? []).filter(person => person.status !== 'REMOVED')
  return { meeting, data: { lines, speakers, marks, labels, canEdit, people,
    audioEnd: first.audioExpiresAt, textEnd: first.transcriptExpiresAt } }
}

type Review = NonNullable<Awaited<ReturnType<typeof loadReview>>['data']>

function failure(error: unknown) {
  if (error instanceof ApiError) {
    if (error.code === 'TRANSCRIPT_EXPIRED') return 'Phiên âm đã hết hạn lưu.'
    if ([403, 404].includes(error.status)) return 'Không tìm thấy cuộc họp hoặc bạn không có quyền xem.'
  }
  return 'Chưa tải được phiên âm. Hãy kiểm tra kết nối.'
}

const progress: Record<Processing['status'], string> = {
  NOT_STARTED: 'Đang chờ xử lý sau họp',
  PENDING: 'Đang chờ xử lý sau họp',
  TRANSCRIBING: 'Đang hoàn tất phiên âm',
  SUMMARIZING: 'Đang tạo tóm tắt',
  EXTRACTING: 'Đã tạo tóm tắt, đang trích xuất công việc',
  COMPLETED: 'Đã xử lý xong',
  FAILED: 'Chưa thể hoàn tất xử lý',
}

const reasons: Record<string, string> = {
  INSUFFICIENT_CONTENT: 'Phiên âm chưa đủ 50 từ để tự động tạo tóm tắt.',
  LLM_UNAVAILABLE: 'Dịch vụ tóm tắt chưa sẵn sàng.',
  LLM_MODE_UNAVAILABLE: 'Chế độ AI của cuộc họp chưa được cấu hình.',
  TRANSCRIPTION_FAILED: 'Không thể hoàn tất phiên âm.',
  EXTRACTION_FAILED: 'Đã tạo tóm tắt nhưng chưa trích xuất được công việc.',
}

function ProcessingStatus({ id }: { id: string }) {
  const client = useQueryClient()
  const previous = useRef<Processing['status'] | undefined>(undefined)
  const query = useQuery({
    queryKey: ['meeting-processing', id],
    queryFn: ({ signal }) => reviewApi.minutesState(id, signal),
    gcTime: 0, retry: false,
    refetchInterval: q => q.state.error || ['COMPLETED', 'FAILED'].includes(q.state.data?.processing.status ?? '') ? false : 5000,
  })
  const status = query.data?.processing.status
  useEffect(() => {
    if (status && previous.current && previous.current !== status &&
        ['SUMMARIZING', 'EXTRACTING', 'COMPLETED', 'FAILED'].includes(status)) {
      void client.invalidateQueries({ queryKey: ['transcript-review', id] })
    }
    previous.current = status
  }, [client, id, status])
  if (query.isPending) return <Skeleton className="h-6 w-56" />
  if (query.isError || !status) return <p>Chưa tải được tiến độ.{' '}
    <Button variant="outline" disabled={query.isFetching} onClick={() => void query.refetch()}>Thử lại</Button>
  </p>
  return <p role="status" className="rounded-md border border-border p-3 text-sm">
    {status === 'FAILED' ? reasons[query.data?.processing.failureReason ?? ''] ?? progress.FAILED : progress[status]}
  </p>
}

export function ReviewPage() {
  const { meetingId = '' } = useParams()
  const [params] = useSearchParams()
  const review = useQuery({
    queryKey: ['transcript-review', meetingId],
    queryFn: ({ signal }) => loadReview(meetingId, signal),
    gcTime: 0, staleTime: 0, retry: false,
  })
  if (review.isPending) return <Skeleton className="h-64" aria-label="Đang tải phiên âm" />
  if (review.isError) return <div role="alert" className="space-y-3">
    <p>{failure(review.error)}</p><Button onClick={() => void review.refetch()}>Thử lại</Button>
  </div>
  const { meeting, data } = review.data
  // Chưa họp xong thì chưa có gì để xem lại: hiện thông tin cuộc họp, hoặc mở phòng chờ khi đang họp.
  if (!data) return <MeetingOverview meetingId={meetingId} />
  const path = '/meetings/' + encodeURIComponent(meetingId)
  const host = meeting.myRole === 'HOST'
  return <section className="mx-auto max-w-5xl space-y-6">
    <PageHeader title={meeting.title} back={{ to: '/meetings?tab=ended', label: 'Cuộc họp' }}
      description={meeting.startedAt && 'Họp lúc ' + formatDateTime(meeting.startedAt)}
      actions={<Button asChild><Link to={path + '/minutes'} state={{ back: { to: path, label: 'Phiên âm cuộc họp' } }}><NotebookText aria-hidden />Biên bản</Link></Button>} />
    <nav aria-label="Phần khác của cuộc họp" className="flex flex-wrap gap-2">
      <Button asChild size="sm" variant="outline"><Link to={path + '/questions'}><MessageCircleQuestion aria-hidden />Hỏi đáp về cuộc họp</Link></Button>
      {host && <Button asChild size="sm" variant="outline"><Link to={path + '/task-suggestions'}><ListChecks aria-hidden />Duyệt công việc</Link></Button>}
      {host && <Button asChild size="sm" variant="outline"><Link to={path + '/focus-report'}><Focus aria-hidden />Báo cáo tập trung</Link></Button>}
    </nav>
    <ProcessingStatus key={meetingId} id={meetingId} />
    <Timeline key={meetingId + '/' + params.get('segmentId')} id={meetingId} data={data} target={params.get('segmentId')} />
  </section>
}

function Timeline({ id, data, target }: { id: string; data: Review; target: string | null }) {
  const { lines, speakers, marks, audioEnd, textEnd, canEdit, labels, people } = data
  const client = useQueryClient()
  const [editing, edit] = useState<EditTarget | null>(null)
  const [suggest, setSuggest] = useState(false)
  const [selected, select] = useState<string[]>([])
  const [q, setQuery] = useState('')
  const [position, move] = useState(0)
  const search = useQuery({
    queryKey: ['transcript-search', id, q],
    queryFn: ({ signal }) => searchApi.meeting(id, q, signal),
    enabled: !!q, retry: false, gcTime: 0, staleTime: 0,
  })
  const hits = (search.data?.matches ?? []).filter(hit => !selected.length || selected.includes(hit.speaker.speakerKey))
  const matches = new Map(hits.map(hit => [hit.segmentId, hit]))
  const current = q ? hits[position]?.segmentId : target
  const [playing, play] = useState<{ id: string; url: string } | null>(null)
  const [busy, setBusy] = useState('')
  const [deleted, setDeleted] = useState<string | null>(null)
  const [blocked, block] = useState('')
  const pending = useRef<AbortController | null>(null)
  const evidence = useRef<HTMLLIElement>(null)
  useEffect(() => () => pending.current?.abort(), [])
  useEffect(() => {
    if (current) evidence.current?.scrollIntoView?.({ block: 'center' })
  }, [current, data])
  const [now, setNow] = useState(() => Date.now())
  useEffect(() => {
    const next = [audioEnd, textEnd].map(value => value ? Date.parse(value) : 0).filter(t => t > now)
    if (!next.length) return
    const delay = Math.min(2_000_000_000, Math.max(1, Math.min(...next) - Date.now()))
    const timer = setTimeout(() => setNow(Date.now()), delay)
    return () => clearTimeout(timer)
  }, [now, audioEnd, textEnd])
  const audioGone = deleted !== null || (audioEnd && Date.parse(audioEnd) <= now)
  const unavailable = audioGone || lines.every(line => line.audioAvailable === false)
  const visible = lines.filter(line => !selected.length || selected.includes(line.speaker.speakerKey))
  const entries = [
    ...visible.map(line => ({ at: line.startMs, line })),
    ...marks.map(mark => ({ at: mark.at, mark })),
  ].sort((a, b) => a.at - b.at)

  async function refresh(saved: boolean) {
    move(0)
    select([])
    await Promise.all([
      client.invalidateQueries({ queryKey: ['transcript-review', id] }),
      client.invalidateQueries({ queryKey: ['transcript-search', id] }),
      client.invalidateQueries({ queryKey: ['team-transcript-search'] }),
    ])
    edit(null)
    if (saved) {
      const state = await client.fetchQuery({
        queryKey: ['meeting-processing', id], queryFn: ({ signal }) => reviewApi.minutesState(id, signal),
        staleTime: 0, retry: false,
      }).catch(() => undefined)
      setSuggest(state?.status === 'DRAFT')
    }
  }

  const editor = editing && canEdit && <TranscriptEditor meetingId={id} target={editing}
    people={people} cancel={() => edit(null)} refresh={refresh} />

  async function listen(line: RestLine, sample = false) {
    pending.current?.abort()
    const request = new AbortController()
    pending.current = request
    play(null)
    setBusy(line.segmentId)
    try {
      const result = await reviewApi.audio(id, line.segmentId, request.signal)
      if (!request.signal.aborted) play({ id: (sample ? 'sample:' : '') + line.segmentId, url: result.url })
    } catch (error) {
      if (request.signal.aborted) return
      if (error instanceof ApiError && error.code === 'AUDIO_EXPIRED') {
        setDeleted(typeof error.body?.deletedAt === 'string' ? error.body.deletedAt : audioEnd ?? '')
      } else if (error instanceof ApiError && [403, 404, 410].includes(error.status)) {
        block(failure(error))
      } else toast.error('Chưa tải được âm thanh. Hãy thử lại.')
    } finally {
      if (!request.signal.aborted) setBusy('')
    }
  }

  async function copyAll() {
    const text = lines.map(l => '[' + clock(l.startMs) + '] ' + speakers.get(l.speaker.speakerKey) + ': ' + l.text)
    try {
      await navigator.clipboard.writeText(text.join('\n'))
      toast.success('Đã sao chép toàn bộ phiên âm.')
    } catch {
      toast.error('Không thể ghi vào bộ nhớ tạm.')
    }
  }

  if (blocked) return <p role="alert">{blocked}</p>
  if (search.error instanceof ApiError && [401, 403, 404, 410].includes(search.error.status)) {
    return <p role="alert">{failure(search.error)}</p>
  }
  if (textEnd && Date.parse(textEnd) <= now) return <p role="alert">Phiên âm đã hết hạn lưu.</p>
  if (!lines.length) return <p>Chưa có đoạn phiên âm.</p>
  const deletedAt = deleted || audioEnd
  return <div className="space-y-4">
    <div className="flex flex-wrap items-center justify-between gap-2 border-b pb-3">
      <h2 className="text-lg font-semibold">Phiên âm <span className="text-sm font-normal text-muted-foreground">({visible.length} đoạn)</span></h2>
      <Button size="sm" variant="outline" onClick={() => void copyAll()}><Copy />Sao chép toàn bộ</Button>
    </div>
    <div className="space-y-1 text-sm text-muted-foreground">
      {unavailable ? <p>Audio đã bị xóa{deletedAt ? ' ngày ' + formatDateTime(deletedAt) : ''}.</p>
        : audioEnd && <p>Audio được lưu đến {formatDateTime(audioEnd)}.</p>}
      {textEnd && <p>Phiên âm được lưu đến {formatDateTime(textEnd)}.</p>}
    </div>
    {canEdit && suggest && <p role="status" className="rounded-md bg-muted p-3 text-sm">
      Biên bản vẫn là bản nháp. Bạn có thể tạo lại tóm tắt để cập nhật các thay đổi trong phiên âm.
    </p>}
    {canEdit && labels.some(label => label.segmentCount > 0) && <details className="rounded-lg border p-3">
      <summary className="cursor-pointer font-medium">Gán người nói</summary>
      <p className="mt-2 text-sm text-muted-foreground">Nghe đoạn mẫu rồi chọn người nói cho từng nhãn.
        Các đoạn đã đổi người nói riêng sẽ được giữ nguyên.</p>
      {labels.filter(label => label.segmentCount > 0).map(label =>
        <section key={label.label} className="mt-3 space-y-2 border-t pt-3 text-sm">
          <div className="flex flex-wrap items-center gap-2">
            <strong>{label.displayName}</strong>
            <span className="mr-auto text-muted-foreground">{label.label}, {label.segmentCount} đoạn</span>
            <Button size="sm" variant="outline" disabled={!!editing} onClick={() => edit(label)}
              aria-label={'Gán tên cho ' + label.label}>Gán tên</Button>
          </div>
          {label.samples.map(sample => <div key={sample.segmentId}>
            <div className="flex items-center gap-2">
              <span className="tabular-nums text-muted-foreground">{clock(sample.startMs)}</span>
              <span className="line-clamp-2 min-w-0 flex-1 break-words">{sample.text}</span>
              {!unavailable && sample.audioAvailable !== false &&
                <Button size="sm" variant="ghost" disabled={busy === sample.segmentId}
                  aria-label={'Nghe mẫu ' + label.label + ' lúc ' + clock(sample.startMs)}
                  onClick={() => void listen(sample, true)}><Play />Nghe mẫu</Button>}
            </div>
            {!unavailable && playing?.id === 'sample:' + sample.segmentId &&
              <audio key={playing.url} className="w-full" src={playing.url} controls autoPlay
                aria-label={'Audio mẫu ' + label.label} onError={() => { play(null); toast.error('Không thể phát audio.') }} />}
          </div>)}
          {editing && 'label' in editing && editing.label === label.label && editor}
        </section>)}
    </details>}
    <div className="sticky top-0 z-10 space-y-2 bg-background py-2">
      <SearchBox label="Tìm trong cuộc họp này" onSearch={value => { move(0); setQuery(value) }} />
      {q && search.isPending && <Skeleton className="h-8" aria-label="Đang tìm đoạn" />}
      {q && search.isError && <div role="alert">Chưa tìm được phiên âm.{' '}
        <Button size="sm" variant="outline" onClick={() => void search.refetch()}>Thử lại</Button>
      </div>}
      {q && search.isSuccess && <div className="flex flex-wrap items-center gap-2 text-sm">
        <span role="status" className="mr-auto">{hits.length ? (position + 1) + ' / ' + hits.length + ' đoạn khớp'
          : 'Không tìm thấy đoạn phù hợp.'}</span>
        {search.data.total > search.data.matches.length &&
          <span>Hiện tối đa 500 trong {search.data.total} đoạn. Hãy nhập từ khóa cụ thể hơn.</span>}
        <Button size="sm" variant="outline" disabled={!position} onClick={() => move(position - 1)}>Trước</Button>
        <Button size="sm" variant="outline" disabled={position + 1 >= hits.length} onClick={() => move(position + 1)}>Sau</Button>
      </div>}
    </div>
    <div role="group" aria-label="Lọc theo người nói" className="flex flex-wrap gap-2">
      <Button size="sm" variant={selected.length ? 'outline' : 'default'} disabled={!!editing} aria-pressed={!selected.length}
        onClick={() => { move(0); select([]) }}>Tất cả</Button>
      {[...speakers].map(([key, name]) => <Button size="sm" key={key}
        variant={selected.includes(key) ? 'default' : 'outline'} disabled={!!editing} aria-pressed={selected.includes(key)}
        onClick={() => {
          pending.current?.abort()
          setBusy('')
          play(null)
          move(0)
          select(keys => keys.includes(key) ? keys.filter(k => k !== key) : [...keys, key])
        }}>{name}</Button>)}
    </div>
    {target && !lines.some(l => l.segmentId === target) && <p role="status">Không tìm thấy đoạn được dẫn.</p>}
    <ol aria-label="Dòng thời gian phiên âm" className="sheet">
      {entries.map(entry => {
        if ('mark' in entry) {
          const { mark } = entry
          return <li key={mark.id} className="sheet-row bg-highlight/35 text-sm">
            <span>{clock(mark.at)}</span><span className="flex items-center gap-2"><mark.icon size={15} className="shrink-0" aria-hidden />{mark.label}</span>
          </li>
        }
        const { line } = entry
        const name = speakers.get(line.speaker.speakerKey)
        const at = clock(line.startMs)
        const active = current === line.segmentId
        const match = matches.get(line.segmentId)
        return <li key={line.segmentId} ref={active ? evidence : undefined} aria-current={active || undefined}
          className="sheet-row aria-current:bg-highlight/30">
          <span>{at}</span>
          <div className="space-y-2"><div className="flex items-start gap-3">
            <div className="min-w-0 flex-1">
              <strong className="text-sm font-semibold text-primary">{name}</strong>
              {line.edited && <span className="ml-2 text-xs text-muted-foreground">Đã sửa</span>}
              <p className={line.lowConfidence ? 'text-muted-foreground' : ''}>
                {match ? <Highlight match={match} /> : line.text}
              </p>
            </div>
            {canEdit && <Button size="sm" variant="ghost" aria-label={'Sửa đoạn lúc ' + at}
              disabled={!!editing} onClick={() => edit(line)}>Sửa</Button>}
            {!unavailable && line.audioAvailable !== false &&
              <Button variant="ghost" size="sm" aria-label={'Nghe ' + name + ' lúc ' + at}
                disabled={busy === line.segmentId} onClick={() => void listen(line)}>
                <Play />{busy === line.segmentId ? 'Đang tải…' : 'Nghe'}
              </Button>}
          </div>
          {editing && 'segmentId' in editing && editing.segmentId === line.segmentId && editor}
          {!unavailable && playing?.id === line.segmentId && <audio controls autoPlay key={playing.url} src={playing.url}
            className="w-full" aria-label={'Audio lúc ' + at}
            onError={() => { play(null); toast.error('Không thể phát audio. Bấm Nghe để lấy liên kết mới.') }} />}
        </div></li>
      })}
    </ol>
  </div>
}
