import { describe, expect, it } from 'vitest'
import { clockOffsetFrom, clockOffsetFromDate } from './clock'

const serverSecond = Date.parse('Sat, 19 Dec 2026 02:00:00 GMT')

describe('clockOffsetFromDate', () => {
  it('máy chậm 5 giây thì cộng khoảng 5 giây', () => {
    // Máy gửi lúc 01:59:55.100, nhận lúc 01:59:55.300; server ghi 02:00:00.
    const sentAt = serverSecond - 4_900
    expect(clockOffsetFromDate('Sat, 19 Dec 2026 02:00:00 GMT', sentAt, sentAt + 200)).toBe(5_300)
  })

  it('máy nhanh 3 giây thì trừ', () => {
    const sentAt = serverSecond + 3_400
    expect(clockOffsetFromDate('Sat, 19 Dec 2026 02:00:00 GMT', sentAt, sentAt + 200)).toBe(-3_000)
  })

  it('lệch dưới 1 giây coi như không lệch', () => {
    expect(clockOffsetFromDate('Sat, 19 Dec 2026 02:00:00 GMT', serverSecond, serverSecond + 300)).toBe(0)
  })

  it('không có header, header hỏng hoặc phản hồi quá chậm thì trả 0', () => {
    const sentAt = serverSecond - 10_000
    expect(clockOffsetFromDate(null, sentAt, sentAt + 100)).toBe(0)
    expect(clockOffsetFromDate('hôm qua', sentAt, sentAt + 100)).toBe(0)
    expect(clockOffsetFromDate('Sat, 19 Dec 2026 02:00:00 GMT', sentAt, sentAt + 6_000)).toBe(0)
  })

  it('đọc header Date từ phản hồi của api()', () => {
    const sentAt = serverSecond - 9_500
    const headers = new Headers({ Date: 'Sat, 19 Dec 2026 02:00:00 GMT' })
    expect(clockOffsetFrom({ headers, sentAt, receivedAt: sentAt })).toBe(10_000)
    expect(clockOffsetFrom({ headers: new Headers(), sentAt, receivedAt: sentAt })).toBe(0)
  })
})
