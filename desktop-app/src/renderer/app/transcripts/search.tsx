import { zodResolver } from '@hookform/resolvers/zod'
import { useQuery } from '@tanstack/react-query'
import { Search, X } from 'lucide-react'
import { Fragment, useState } from 'react'
import { useForm } from 'react-hook-form'
import { Link } from 'react-router'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Skeleton } from '@/components/ui/skeleton'
import { searchApi, type SearchMatch } from '@/lib/api/transcripts'
import { formatDateTime, formatOffset } from '@/lib/format'
import { transcriptSearchSchema } from '@/schemas/forms'

export function Highlight({ match }: { match: SearchMatch }) {
  // Vị trí API theo ký tự Unicode. Không cắt đôi emoji hoặc render HTML của người nói.
  const chars = Array.from(match.text)
  const parts = match.highlights.map(({ start, end }, i) => <Fragment key={start}>
    {chars.slice(match.highlights[i - 1]?.end ?? 0, start).join('')}
    <mark className="rounded-sm bg-highlight px-0.5 font-semibold text-highlight-foreground">{chars.slice(start, end).join('')}</mark>
  </Fragment>)
  return <>{parts}{chars.slice(match.highlights.at(-1)?.end ?? 0).join('')}</>
}

export function SearchBox({ label, onSearch }: { label: string; onSearch: (q: string) => void }) {
  const { register, handleSubmit, reset, formState: { errors, isDirty } } = useForm({
    defaultValues: { q: '' }, resolver: zodResolver(transcriptSearchSchema),
  })
  return <form role="search" aria-label={label} onSubmit={handleSubmit(({ q }) => onSearch(q))}>
    <div className="flex items-center gap-2">
      <Input type="search" placeholder={label} aria-label={label} aria-invalid={!!errors.q}
        {...register('q', { onChange: () => onSearch('') })} />
      <Button type="submit" size="sm"><Search />Tìm</Button>
      {isDirty && <Button type="button" size="icon" variant="ghost" aria-label="Xóa tìm kiếm"
        onClick={() => { reset(); onSearch('') }}><X /></Button>}
    </div>
    {errors.q && <p role="alert" className="mt-1 text-sm text-destructive">{errors.q.message}</p>}
  </form>
}

export function TeamTranscriptSearch({ teamId }: { teamId: string }) {
  const [q, setQuery] = useState('')
  const [page, setPage] = useState(0)
  const result = useQuery({
    queryKey: ['team-transcript-search', teamId, q, page],
    queryFn: ({ signal }) => searchApi.team(teamId, q, page, signal),
    enabled: !!q, retry: false, gcTime: 0, staleTime: 0,
  })
  const data = result.data
  return <section className="space-y-3 rounded-lg border bg-card p-5" aria-label="Tìm phiên âm trong nhóm">
    <h2 className="font-semibold">Tìm trong phiên âm</h2>
    <SearchBox label="Từ khóa trong các cuộc họp của nhóm" onSearch={value => { setPage(0); setQuery(value) }} />
    {q && result.isPending && <Skeleton className="h-16" aria-label="Đang tìm phiên âm" />}
    {q && result.isError && <div role="alert">Chưa tìm được phiên âm.{' '}
      <Button variant="outline" size="sm" onClick={() => void result.refetch()}>Thử lại</Button>
    </div>}
    {q && result.isSuccess && data && <>
      <p role="status" className="text-sm text-muted-foreground">
        {data.page.totalElements ? data.page.totalElements + ' cuộc họp có kết quả' : 'Không tìm thấy đoạn phù hợp.'}
      </p>
      {data.content.map(group => <article key={group.meetingId} className="space-y-2 border-t pt-3">
        <h3 className="font-semibold">{group.title}</h3>
        <p className="text-sm text-muted-foreground">{formatDateTime(group.startedAt)}, {group.total} đoạn khớp</p>
        {group.matches.map(match => <Link key={match.segmentId}
          to={'/meetings/' + encodeURIComponent(group.meetingId) + '?segmentId=' + encodeURIComponent(match.segmentId)}
          className="block rounded-md p-2 text-sm hover:bg-muted focus-visible:ring-2">
          <span className="mr-2 tabular-nums text-muted-foreground">{formatOffset(match.startMs)}</span>
          <strong>{match.speaker.displayName}</strong>
          <p className="break-words"><Highlight match={match} /></p>
        </Link>)}
        {group.total > group.matches.length && <p className="text-sm text-muted-foreground">
          Hiện {group.matches.length} đoạn đầu. Mở cuộc họp để xem thêm.
        </p>}
      </article>)}
      {data.page.totalPages > 1 && <div className="flex items-center justify-between">
        <Button variant="outline" disabled={!page} onClick={() => setPage(page - 1)}>Trang trước</Button>
        <span>Trang {page + 1} / {data.page.totalPages}</span>
        <Button variant="outline" disabled={page + 1 >= data.page.totalPages} onClick={() => setPage(page + 1)}>Trang sau</Button>
      </div>}
    </>}
  </section>
}
