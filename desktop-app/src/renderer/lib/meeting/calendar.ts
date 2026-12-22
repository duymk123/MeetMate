import type { MeetingSummary } from '@/lib/api/meetings'

// Lưới tuần, tháng của SCR-08 (UC-MEET-03 A3). Tuần bắt đầu từ thứ Hai.

/** "2026-12-22" theo múi giờ cho trước. */
export function dayKey(value: string | Date, timeZone?: string): string {
  return new Date(value).toLocaleDateString('en-CA', { timeZone, year: 'numeric', month: '2-digit', day: '2-digit' })
}

function startOfWeek(date: Date): Date {
  const day = new Date(date.getFullYear(), date.getMonth(), date.getDate())
  day.setDate(day.getDate() - ((day.getDay() + 6) % 7))
  return day
}

export type CalendarView = 'week' | 'month'

/** Các ngày của lưới chứa `anchor`: 7 ngày, hoặc đủ các tuần phủ tháng đó. */
export function calendarDays(anchor: Date, view: CalendarView): Date[] {
  const first = startOfWeek(view === 'week' ? anchor : new Date(anchor.getFullYear(), anchor.getMonth(), 1))
  const last = view === 'week' ? first : new Date(anchor.getFullYear(), anchor.getMonth() + 1, 0)
  const days: Date[] = []
  const day = new Date(first)
  while (days.length % 7 !== 0 || days.length === 0 || (view === 'month' && day <= last)) {
    days.push(new Date(day))
    day.setDate(day.getDate() + 1)
  }
  return days
}

export function moveAnchor(anchor: Date, view: CalendarView, step: 1 | -1): Date {
  return view === 'week'
    ? new Date(anchor.getFullYear(), anchor.getMonth(), anchor.getDate() + 7 * step)
    : new Date(anchor.getFullYear(), anchor.getMonth() + step, 1)
}

/** Mốc xếp lịch: giờ hẹn, không có thì giờ bắt đầu thật. */
export function meetingTime(meeting: Pick<MeetingSummary, 'scheduledStartAt' | 'startedAt'>): string | null {
  return meeting.scheduledStartAt ?? meeting.startedAt ?? null
}

/** Gom theo ngày, giữ nguyên thứ tự server trả. */
export function groupByDay(meetings: MeetingSummary[]): { key: string; meetings: MeetingSummary[] }[] {
  const groups = new Map<string, MeetingSummary[]>()
  for (const meeting of meetings) {
    const at = meetingTime(meeting)
    const key = at ? dayKey(at, meeting.timezone) : ''
    groups.set(key, [...(groups.get(key) ?? []), meeting])
  }
  return [...groups].map(([key, items]) => ({ key, meetings: items }))
}
