// Định dạng thời gian theo tiếng Việt, theo múi giờ của máy. API trả ISO-8601 UTC.

/** "15/12/2026 11:00". */
export function formatDateTime(iso: string): string {
  const date = new Date(iso)
  const day = date.toLocaleDateString('vi-VN', { day: '2-digit', month: '2-digit', year: 'numeric' })
  const time = date.toLocaleTimeString('vi-VN', { hour: '2-digit', minute: '2-digit' })
  return `${day} ${time}`
}

/** "10:04:20". */
export function formatClockTime(iso: string): string {
  return new Date(iso).toLocaleTimeString('vi-VN')
}

/** Mốc tính từ đầu cuộc họp, không phụ thuộc múi giờ. */
export function formatOffset(ms: number) {
  const s = Math.floor(ms / 1000)
  return [Math.floor(s / 3600), Math.floor(s / 60) % 60, s % 60].map(n => String(n).padStart(2, '0')).join(':')
}

const percent = new Intl.NumberFormat('vi-VN', { style: 'percent', maximumFractionDigits: 1 })

/** 0.747 thành "74,7%". */
export function formatPercent(ratio: number): string {
  return percent.format(ratio)
}

/** "45 giây", "4 phút 20 giây", "1 giờ 2 phút". Từ một giờ trở lên thì bỏ giây. */
export function formatDuration(totalSeconds: number): string {
  const hours = Math.floor(totalSeconds / 3600)
  const minutes = Math.floor((totalSeconds % 3600) / 60)
  const seconds = totalSeconds % 60
  const parts: string[] = []
  if (hours > 0) parts.push(`${hours} giờ`)
  if (minutes > 0) parts.push(`${minutes} phút`)
  if (hours === 0 && seconds > 0) parts.push(`${seconds} giây`)
  return parts.join(' ') || '0 giây'
}

/** "11:00" theo múi giờ cho trước, mặc định múi giờ của máy. */
export function formatTime(iso: string, timeZone?: string): string {
  return new Date(iso).toLocaleTimeString('vi-VN', { hour: '2-digit', minute: '2-digit', timeZone })
}

/** "Thứ Ba, 22 tháng 12". */
export function formatDay(iso: string, timeZone?: string): string {
  const text = new Date(iso).toLocaleDateString('vi-VN', { weekday: 'long', day: 'numeric', month: 'long', timeZone })
  return text.charAt(0).toUpperCase() + text.slice(1)
}

/** "22/12". */
export function formatShortDate(iso: string, timeZone?: string): string {
  return new Date(iso).toLocaleDateString('vi-VN', { day: '2-digit', month: '2-digit', timeZone }).replace('-', '/')
}

/** Giá trị cho ô datetime-local, theo giờ của máy. */
export function toLocalInput(value: string | Date): string {
  const date = new Date(value)
  return new Date(date.getTime() - date.getTimezoneOffset() * 60_000).toISOString().slice(0, 16)
}
