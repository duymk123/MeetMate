import { Button } from '@/components/ui/button'
import { activeNudges, NUDGE_MESSAGES } from '@/lib/focus/nudges'
import { useStore } from '@/lib/store'

/** Lời nhắc riêng trong phòng họp SCR-11 (UC-FOCUS-03). Chỉ lời nhắc S4 có nút "Tôi đang nghe" (A1). */
export function FocusNudges({ onListening }: { onListening: () => void }) {
  const nudges = useStore(activeNudges)
  return (
    <div role="status" aria-label="Nhắc tập trung" className="space-y-2">
      {nudges.map((signal) => (
        <div key={signal} className="flex items-center justify-between gap-4 rounded-lg border bg-muted p-3 text-sm">
          <p>{NUDGE_MESSAGES[signal]}</p>
          {signal === 'S4_IDLE_SILENT' && <Button size="sm" onClick={onListening}>Tôi đang nghe</Button>}
        </div>
      ))}
    </div>
  )
}
