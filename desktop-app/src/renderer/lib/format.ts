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
