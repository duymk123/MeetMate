import { cn } from 'cn'
import { levelToPercent } from '@/audio/pcm'

// Thanh mức âm lượng mic cho phòng chờ SCR-10 (UC-MEET-05 bước 1) và chỉ báo đang nói ở SCR-11. Nhận `level` từ
// useMicLevel hoặc AudioSession.level.

export function MicLevelMeter({ level, className }: { level: number; className?: string }) {
  const percent = levelToPercent(level)
  return (
    <div
      role="meter"
      aria-label="Mức âm lượng mic"
      aria-valuemin={0}
      aria-valuemax={100}
      aria-valuenow={percent}
      className={cn('h-2 w-full overflow-hidden rounded-full bg-muted', className)}
    >
      <div className="h-full rounded-full bg-primary transition-[width] duration-75" style={{ width: `${percent}%` }} />
    </div>
  )
}
