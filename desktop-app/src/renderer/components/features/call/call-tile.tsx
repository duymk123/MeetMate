import { cn } from 'cn'
import { MicOff } from 'lucide-react'
import { useEffect, useRef } from 'react'
import { initials } from '@/lib/initials'
import type { CallPicture } from '@/lib/call/transport'

/** Hình của một camera hoặc màn hình trong cuộc gọi. */
export function CallVideo({ picture, label, className }: { picture: CallPicture; label: string; className?: string }) {
  const video = useRef<HTMLVideoElement>(null)
  useEffect(() => (video.current ? picture.attach(video.current) : undefined), [picture])
  return <video ref={video} autoPlay muted playsInline aria-label={label} className={cn('size-full', className)} />
}

/** Một người trong cuộc gọi: hình camera, hoặc ảnh đại diện khi camera tắt. Viền xanh khi đang nói. */
export function CallTile({ name, avatarUrl, self, speaking, micOn, camera }: {
  name: string
  avatarUrl?: string | null
  self: boolean
  speaking: boolean
  micOn: boolean
  camera: CallPicture | null
}) {
  const label = self ? 'Bạn' : name
  return (
    <li className={cn('relative aspect-video overflow-hidden rounded-md bg-sidebar outline-2 -outline-offset-2 transition-[outline-color]',
      speaking && micOn ? 'outline-success' : 'outline-transparent')}>
      {camera
        ? <CallVideo picture={camera} label={'Hình của ' + (self ? 'bạn' : name)} className={cn('object-cover', self && '-scale-x-100')} />
        : <span aria-hidden className="absolute inset-0 flex items-center justify-center">
            {avatarUrl
              ? <img src={avatarUrl} alt="" className="h-2/5 max-h-24 rounded-full object-cover" />
              : <span className="flex aspect-square h-2/5 max-h-24 items-center justify-center rounded-full bg-sidebar-accent text-2xl font-semibold text-sidebar-accent-foreground">
                  {initials(name)}
                </span>}
          </span>}
      <span className="absolute bottom-1.5 left-1.5 flex max-w-[calc(100%-0.75rem)] items-center gap-1.5 rounded bg-sidebar/80 px-2 py-0.5 text-xs font-medium text-sidebar-primary">
        {!micOn && <MicOff className="size-3.5 shrink-0" role="img" aria-label="Đang tắt mic" />}
        <span className="truncate">{label}</span>
        {speaking && micOn && <span className="sr-only">đang nói</span>}
      </span>
    </li>
  )
}
