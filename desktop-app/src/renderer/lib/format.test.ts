import { expect, it } from 'vitest'
import { formatClockTime, formatDateTime, formatDuration } from './format'

it('đổi số giây sang chữ', () => {
  expect(formatDuration(0)).toBe('0 giây')
  expect(formatDuration(45)).toBe('45 giây')
  expect(formatDuration(120)).toBe('2 phút')
  expect(formatDuration(260)).toBe('4 phút 20 giây')
  expect(formatDuration(3600)).toBe('1 giờ')
  expect(formatDuration(3725)).toBe('1 giờ 2 phút')
})

it('hiện ngày giờ theo múi giờ của máy', () => {
  // Không có Z nên là giờ địa phương, test chạy được ở mọi múi giờ.
  expect(formatDateTime('2026-12-05T09:04:20')).toBe('05/12/2026 09:04')
  expect(formatClockTime('2026-12-05T09:04:20')).toBe('09:04:20')
})
