import { cn } from 'cn'

/** Dấu MeetMate: trang vở có đường lề đỏ và ba dòng chữ. Màu theo chữ của nơi đặt. */
export function Brand({ className }: { className?: string }) {
  return (
    <span className={cn('inline-flex items-center gap-2.5 text-lg font-bold tracking-tight', className)}>
      <svg viewBox="0 0 24 24" className="size-7" aria-hidden>
        <rect x="2" y="2" width="20" height="20" rx="4" fill="currentColor" />
        <path d="M8 2v20" stroke="var(--margin-line)" strokeWidth="1.6" />
        <path d="M11 8h7M11 12h7M11 16h4" stroke="#1f45b0" strokeWidth="1.8" strokeLinecap="round" />
      </svg>
      MeetMate
    </span>
  )
}
