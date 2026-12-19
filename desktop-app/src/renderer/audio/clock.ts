import type { ResponseInfo } from '@/lib/api/client'

// Ước độ lệch giữa đồng hồ Windows và đồng hồ server, để `capturedAtMs` tính theo giờ server (mục "Thu âm" của
// desktop.md). Header `Date` chỉ chính xác tới giây nên lệch dưới 1 giây coi như không lệch. Gateway chưa đưa `Date`
// vào danh sách header CORS cho lộ ra: chưa đọc được thì trả 0, tức tin đồng hồ Windows.

/** Lệch dưới mức này không phân biệt được với sai số làm tròn giây của header `Date`. */
const MIN_OFFSET_MS = 1_000
/** Phản hồi chậm hơn mức này thì không biết server ghi giờ lúc nào, bỏ mẫu. */
const MAX_ROUND_TRIP_MS = 5_000

/** Số ms cộng vào giờ máy để ra giờ server. 0 khi không có header, header hỏng hoặc phản hồi quá chậm. */
export function clockOffsetFromDate(date: string | null, sentAt: number, receivedAt: number): number {
  if (!date) return 0
  const serverSecond = Date.parse(date)
  const roundTrip = receivedAt - sentAt
  if (Number.isNaN(serverSecond) || roundTrip < 0 || roundTrip > MAX_ROUND_TRIP_MS) return 0
  // Server cắt phần lẻ giây: giờ thật nằm trong [giây, giây + 1000), lấy giữa khoảng. Phía máy lấy giữa lượt gửi nhận.
  const offset = Math.round(serverSecond + 500 - (sentAt + receivedAt) / 2)
  return Math.abs(offset) < MIN_OFFSET_MS ? 0 : offset
}

/** Dùng làm `onResponse` của `api()`: `onResponse: (info) => (clockOffsetMs = clockOffsetFrom(info))`. */
export function clockOffsetFrom(info: ResponseInfo): number {
  return clockOffsetFromDate(info.headers.get('Date'), info.sentAt, info.receivedAt)
}
