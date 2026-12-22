import { useQuery, useQueryClient } from '@tanstack/react-query'
import { Bookmark, X } from 'lucide-react'
import { useEffect, useRef, useState } from 'react'
import { toast } from 'sonner'
import { Panel } from '@/components/features/shell/page-header'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { useAction } from '@/hooks/use-api'
import { meetingKeys, meetingsApi, type MeetingBookmark } from '@/lib/api/meetings'
import { formatOffset } from '@/lib/format'

/** Đánh dấu thời điểm quan trọng bằng nút hoặc Ctrl+Shift+B (UC-MEET-08). `active` khi cuộc họp LIVE và tôi trong phòng. */
export function BookmarksPanel({ meetingId, userId, active }: { meetingId: string; userId: string; active: boolean }) {
  const client = useQueryClient()
  const key = meetingKeys.bookmarks(meetingId)
  // Hub không có bản tin bookmark, nên tải lại định kỳ để thấy mốc của người khác.
  const bookmarks = useQuery({ queryKey: key, queryFn: ({ signal }) => meetingsApi.bookmarks(meetingId, signal), refetchInterval: active ? 20_000 : false })
  const { busy, run } = useAction()
  const [note, setNote] = useState('')
  const mark = () => run(() => meetingsApi.addBookmark(meetingId, note.trim() || undefined), (saved) => {
    setNote('')
    client.setQueryData<MeetingBookmark[]>(key, (current) => [...(current ?? []), saved])
    toast.success('Đã đánh dấu mốc ' + formatOffset(saved.offsetMs) + '.')
  })
  const remove = (bookmark: MeetingBookmark) => run(() => meetingsApi.removeBookmark(meetingId, bookmark.bookmarkId), () =>
    client.setQueryData<MeetingBookmark[]>(key, (current) => current?.filter((item) => item.bookmarkId !== bookmark.bookmarkId)))

  const latest = useRef(mark)
  useEffect(() => { latest.current = mark })
  useEffect(() => {
    if (!active) return
    const onKey = (event: KeyboardEvent) => {
      if (event.ctrlKey && event.shiftKey && event.code === 'KeyB' && !event.repeat) {
        event.preventDefault()
        void latest.current()
      }
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [active])

  return (
    <Panel title="Đánh dấu">
      <form className="space-y-2" onSubmit={(event) => { event.preventDefault(); void mark() }}>
        <Input aria-label="Ghi chú cho mốc đánh dấu" placeholder="Ghi chú (tùy chọn)" maxLength={200} value={note}
          disabled={!active} onChange={(event) => setNote(event.target.value)} />
        <Button type="submit" size="sm" variant="outline" className="w-full" disabled={!active || busy}><Bookmark aria-hidden />Đánh dấu lúc này</Button>
        <p className="text-xs text-muted-foreground">Phím tắt Ctrl+Shift+B. AI chú ý hơn tới các mốc này khi tóm tắt.</p>
      </form>
      {bookmarks.isError && <p role="alert" className="text-sm">Chưa tải được mốc đánh dấu. <button type="button" className="underline" onClick={() => void bookmarks.refetch()}>Thử lại</button></p>}
      {!!bookmarks.data?.length && <ul aria-label="Các mốc đã đánh dấu" className="max-h-56 space-y-1.5 overflow-y-auto text-sm">
        {bookmarks.data.map((bookmark) => <li key={bookmark.bookmarkId} className="flex items-start gap-2">
          <span className="text-muted-foreground tabular-nums">{formatOffset(bookmark.offsetMs)}</span>
          <span className="min-w-0 flex-1 break-words">{bookmark.note || bookmark.createdBy.displayName + ' đánh dấu'}</span>
          {bookmark.createdBy.userId === userId && active && <button type="button" disabled={busy} aria-label={'Xóa mốc ' + formatOffset(bookmark.offsetMs)}
            className="rounded p-0.5 text-muted-foreground hover:text-destructive" onClick={() => void remove(bookmark)}><X className="size-3.5" aria-hidden /></button>}
        </li>)}
      </ul>}
    </Panel>
  )
}
