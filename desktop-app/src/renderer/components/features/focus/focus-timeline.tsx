import { useState } from 'react'
import type { MeetingFocusReport, SignalType, WarningDto } from '@/lib/api/focus'
import { SIGNAL_LABELS, WARNING_STATUS_LABELS, warningApp, warningPeriod } from '@/lib/focus/labels'

const TICK_STEPS_MINUTES = [1, 2, 5, 10, 15, 30, 60]
const MAX_TICKS = 7
const SIGNALS = Object.keys(SIGNAL_LABELS) as SignalType[]

const endOf = (warning: WarningDto): number => (warning.offsetMs ?? 0) + (warning.durationSeconds ?? 0) * 1000

/** Các mốc tròn phút trên trục, tối đa MAX_TICKS mốc. */
function ticksFor(lengthMs: number): number[] {
  const minutes = lengthMs / 60_000
  const step = TICK_STEPS_MINUTES.find((value) => minutes / value < MAX_TICKS) ?? 120
  return Array.from({ length: Math.floor(minutes / step) + 1 }, (_, index) => index * step)
}

interface FocusTimelineProps {
  report: MeetingFocusReport
  onSelect(userId: string): void
}

/**
 * Cảnh báo trên trục thời gian cuộc họp (UC-FOCUS-05 bước 5). Mỗi dòng là một tín hiệu của một người, nên hai tín hiệu
 * xảy ra cùng lúc không che nhau. Người không có cảnh báo chỉ có trong bảng phía trên.
 */
export function FocusTimeline({ report, onSelect }: FocusTimelineProps) {
  const [active, setActive] = useState<WarningDto | null>(null)
  const timeline = report.timeline ?? []
  if (timeline.length === 0) return <p>Không có cảnh báo nào trong cuộc họp này.</p>

  // Báo cáo không có độ dài cuộc họp: lấy mốc xa nhất biết được.
  const lengthMs = Math.max(60_000, ...timeline.map(endOf),
    ...report.participants.map((person) => (person.monitoredSeconds + person.selfPausedSeconds) * 1000))
  const at = (ms: number) => `${(ms / lengthMs) * 100}%`
  const people = report.participants
    .map((person) => ({ person, warnings: timeline.filter((warning) => warning.userId === person.userId) }))
    .filter(({ warnings }) => warnings.length > 0)

  return (
    <div className="space-y-3 rounded-lg border p-4">
      {people.map(({ person, warnings }) => (
        <div key={person.userId} role="group" aria-label={person.displayName} className="space-y-1">
          <p className="text-sm font-medium">{person.displayName}</p>
          {SIGNALS.filter((signal) => warnings.some((warning) => warning.signal === signal)).map((signal) => (
            <div key={signal} className="grid grid-cols-[13rem_1fr] items-center gap-3">
              <span className="text-xs text-muted-foreground">{SIGNAL_LABELS[signal]}</span>
              <div className="relative h-6">
                <div className="absolute inset-x-0 top-1/2 border-t" />
                {warnings.filter((warning) => warning.signal === signal).map((warning) => (
                  <button key={warning.warningId} type="button" aria-label={describe(warning)}
                    className="group absolute inset-y-0 min-w-1.5 outline-none"
                    style={{ left: at(warning.offsetMs ?? 0), width: at(endOf(warning) - (warning.offsetMs ?? 0)) }}
                    onMouseEnter={() => setActive(warning)} onMouseLeave={() => setActive(null)}
                    onFocus={() => setActive(warning)} onBlur={() => setActive(null)}
                    onClick={() => onSelect(warning.userId)}>
                    <span className={'block h-2.5 rounded-sm group-hover:opacity-70 group-focus-visible:ring-2 group-focus-visible:ring-ring group-focus-visible:ring-offset-2 '
                      + (warning.status === 'DISMISSED' ? 'bg-muted-foreground/40' : 'bg-primary')} />
                  </button>
                ))}
              </div>
            </div>
          ))}
        </div>
      ))}
      <div aria-hidden className="grid grid-cols-[13rem_1fr] gap-3 text-xs text-muted-foreground">
        <span>Phút thứ</span>
        <div className="relative h-4">
          {ticksFor(lengthMs).map((minute) => (
            <span key={minute} className="absolute -translate-x-1/2 first:translate-x-0" style={{ left: at(minute * 60_000) }}>
              {minute}
            </span>
          ))}
        </div>
      </div>
      <p className="min-h-5 text-sm">
        {active ? describe(active) : <span className="text-muted-foreground">Trỏ vào một vạch để xem chi tiết, bấm để mở báo cáo của người đó.</span>}
      </p>
      {timeline.some((warning) => warning.status === 'DISMISSED') && (
        <p className="text-xs text-muted-foreground">Vạch nhạt là cảnh báo chủ trì đã bỏ, không tính vào số liệu.</p>
      )}
    </div>
  )
}

function describe(warning: WarningDto): string {
  const app = warningApp(warning)
  return `${SIGNAL_LABELS[warning.signal]}${app ? ` · ${app}` : ''} · ${warningPeriod(warning)} · ${WARNING_STATUS_LABELS[warning.status]}`
}
