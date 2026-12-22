import { cn } from 'cn'
import { initials } from '@/lib/initials'

/** Ảnh đại diện nhỏ, không có ảnh thì chữ cái đầu của tên gọi. Tên luôn hiện bằng chữ bên cạnh nên ảnh để trang trí. */
export function Avatar({ name, url, className }: { name: string; url?: string | null; className?: string }) {
  const size = cn('size-7 shrink-0 rounded-full', className)
  if (url) return <img src={url} alt="" aria-hidden className={cn(size, 'object-cover')} />
  return (
    <span aria-hidden className={cn(size, 'inline-flex items-center justify-center bg-secondary text-xs font-semibold text-secondary-foreground')}>
      {initials(name)}
    </span>
  )
}
