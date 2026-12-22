import { cn } from 'cn'
import { TriangleAlert } from 'lucide-react'
import { Button } from '@/components/ui/button'
import { activeNudges, activeWarnings, NUDGE_MESSAGES, WARNING_MESSAGES } from '@/lib/focus/nudges'
import { useStore } from '@/lib/store'

/**
 * Thanh nhắc và cảnh báo ở đầu khung app (UC-FOCUS-03, 04), hiện ở mọi màn hình tới khi tín hiệu hết. Đỏ là đã thành
 * cảnh báo. Chỉ S4 có nút "Tôi đang nghe" (UC-FOCUS-03 A1).
 */
export function FocusNudges({ onListening }: { onListening: () => void }) {
  const nudges = useStore(activeNudges)
  const warnings = useStore(activeWarnings)
  return (
    <div role="status" aria-label="Nhắc tập trung">
      {nudges.map((signal) => {
        const warned = warnings.includes(signal)
        return (
          <div key={signal} className={cn('flex flex-wrap items-center gap-x-3 gap-y-2 px-8 py-2.5 text-sm font-medium',
            warned ? 'bg-destructive text-white' : 'border-b bg-warning/15')}>
            <TriangleAlert className="size-4 shrink-0" aria-hidden />
            <p>{(warned ? WARNING_MESSAGES : NUDGE_MESSAGES)[signal]}</p>
            {signal === 'S4_IDLE_SILENT' && <Button size="sm" variant={warned ? 'outline' : 'default'} className={cn('ml-auto', warned && 'text-foreground')} onClick={onListening}>Tôi đang nghe</Button>}
          </div>
        )
      })}
    </div>
  )
}
