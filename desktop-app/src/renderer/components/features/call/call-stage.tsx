import { cn } from 'cn'
import { LoaderCircle, Maximize2, Minimize2, RotateCcw } from 'lucide-react'
import { useEffect, useState } from 'react'
import { CallControls } from '@/components/features/call/call-controls'
import { CallTile, CallVideo } from '@/components/features/call/call-tile'
import { Button } from '@/components/ui/button'
import type { MeetingDetail } from '@/lib/api/meetings'
import { call } from '@/lib/call/call'
import type { CallPerson, CallPicture } from '@/lib/call/transport'
import { useStore } from '@/lib/store'

const columns = (count: number): string =>
  count <= 1 ? 'mx-auto max-w-xl' : count <= 4 ? 'grid-cols-2' : count <= 9 ? 'grid-cols-3' : 'grid-cols-4'

/** Cuộc gọi video ở SCR-11 của cuộc họp trong MeetMate (UC-MEET-05 A7): màn hình chia sẻ, lưới hình, nút điều khiển. */
export function CallStage({ meeting }: { meeting: MeetingDetail }) {
  const { status, error, ended, people } = useStore(call.state)
  const [picked, setPicked] = useState<string | null>(null)
  const known = new Map(meeting.invitees?.map((person) => [person.userId, person]))
  const nameOf = ({ userId }: CallPerson): string => known.get(userId)?.displayName ?? 'Người tham gia'
  // Người khác trước, mình sau cùng. Không xem lại màn hình mình đang chia sẻ, tránh hình lồng nhau.
  const ordered = [...people].sort((a, b) => Number(a.self) - Number(b.self) || nameOf(a).localeCompare(nameOf(b), 'vi'))
  const shared = ordered.filter((person) => person.screen && !person.self)
  const main = shared.find((person) => person.userId === picked) ?? shared[0]
  const sharing = people.some((person) => person.self && person.screen)

  return (
    <section aria-label="Cuộc gọi" className="space-y-3 rounded-lg border bg-card p-4">
      {status === 'failed' ? (
        <div role="status" className="flex flex-wrap items-center gap-3 rounded-md bg-warning/12 p-3 text-sm">
          <p className="mr-auto">{error}</p>
          <Button size="sm" variant="outline" onClick={() => call.retry()}><RotateCcw aria-hidden />{ended ? 'Gọi lại ở máy này' : 'Thử lại'}</Button>
        </div>
      ) : status !== 'connected' && (
        <p role="status" className="flex items-center gap-2 rounded-md bg-muted p-3 text-sm">
          <LoaderCircle className="size-4 shrink-0 animate-spin motion-reduce:animate-none" aria-hidden />
          {error ?? (status === 'reconnecting' ? 'Mất kết nối, đang nối lại cuộc gọi…' : 'Đang vào cuộc gọi…')}
        </p>
      )}
      {sharing && <p role="status" className="rounded-md bg-live/10 p-3 text-sm text-live">Bạn đang chia sẻ màn hình. Mọi người thấy tất cả những gì hiện trên màn hình đó.</p>}
      {main?.screen && <SharedScreen key={main.userId} picture={main.screen} name={nameOf(main)} />}
      {shared.length > 1 && (
        <div role="group" aria-label="Chọn màn hình đang xem" className="flex flex-wrap gap-2">
          {shared.map((person) => <Button key={person.userId} size="sm" variant={person === main ? 'secondary' : 'ghost'} aria-pressed={person === main}
            onClick={() => setPicked(person.userId)}>Màn hình của {nameOf(person)}</Button>)}
        </div>
      )}
      {ordered.length > 0 && (
        <ul aria-label="Người trong cuộc gọi" className={cn('grid gap-2', main ? 'grid-cols-4' : columns(ordered.length))}>
          {ordered.map((person) => (
            <CallTile key={person.userId} name={nameOf(person)} avatarUrl={known.get(person.userId)?.avatarUrl} self={person.self}
              speaking={person.speaking} micOn={person.micOn} camera={person.camera} />
          ))}
        </ul>
      )}
      {status === 'connected' && people.length === 1 && <p className="text-center text-sm text-muted-foreground">Chưa có ai khác trong cuộc gọi.</p>}
      <CallControls status={meeting.status} />
    </section>
  )
}

/** Màn hình người khác đang chia sẻ. "Phóng to" phủ kín cửa sổ app, Esc để thu nhỏ. */
function SharedScreen({ picture, name }: { picture: CallPicture; name: string }) {
  const [large, setLarge] = useState(false)
  useEffect(() => {
    if (!large) return
    const close = (event: KeyboardEvent): void => {
      if (event.key === 'Escape') setLarge(false)
    }
    window.addEventListener('keydown', close)
    return () => window.removeEventListener('keydown', close)
  }, [large])
  return (
    <figure className={cn('overflow-hidden bg-sidebar', large ? 'fixed inset-0 z-50 m-0' : 'relative aspect-video rounded-md')}>
      <CallVideo picture={picture} label={'Màn hình của ' + name} className="object-contain" />
      <figcaption className="absolute bottom-2 left-2 rounded bg-sidebar/80 px-2 py-0.5 text-xs font-medium text-sidebar-primary">Màn hình của {name}</figcaption>
      <Button size="sm" variant="secondary" className="absolute right-2 bottom-2" onClick={() => setLarge(!large)}>
        {large ? <Minimize2 aria-hidden /> : <Maximize2 aria-hidden />}{large ? 'Thu nhỏ' : 'Phóng to'}
      </Button>
    </figure>
  )
}
