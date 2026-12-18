import { describe, expect, it } from 'vitest'
import type { NotificationDto } from '@/lib/api/notifications'
import { shouldShowOsNotification } from './os-notification'

const notification: NotificationDto = {
  notificationId: 'n-1',
  type: 'MINUTES_PUBLISHED',
  title: 'Biên bản đã phát hành',
  body: 'Họp tuần',
  link: 'meetmate://meetings/m-1/minutes',
  meetingId: 'm-1',
  read: false,
  createdAt: '2026-12-19T08:00:00Z',
}
const away = { windowFocused: false, activeMeetingId: null, preferences: null }

describe('thông báo Windows', () => {
  it('cửa sổ không được chọn thì hiện, đang chọn thì không (bước 4)', () => {
    expect(shouldShowOsNotification(notification, away)).toBe(true)
    expect(shouldShowOsNotification(notification, { ...away, windowFocused: true })).toBe(false)
  })

  it('theo tùy chọn osNotification của loại đó; chưa tải được tùy chọn thì vẫn hiện', () => {
    const off = { items: [{ type: 'MINUTES_PUBLISHED', email: true, osNotification: false }] }
    const on = { items: [{ type: 'MINUTES_PUBLISHED', email: true, osNotification: true }] }
    expect(shouldShowOsNotification(notification, { ...away, preferences: off })).toBe(false)
    expect(shouldShowOsNotification(notification, { ...away, preferences: on })).toBe(true)
    expect(shouldShowOsNotification(notification, { ...away, preferences: { items: [] } })).toBe(true)
  })

  it('đang họp thì chỉ hiện thông báo của chính cuộc họp đó (A3)', () => {
    expect(shouldShowOsNotification(notification, { ...away, activeMeetingId: 'm-1' })).toBe(true)
    expect(shouldShowOsNotification(notification, { ...away, activeMeetingId: 'm-2' })).toBe(false)
    expect(shouldShowOsNotification({ ...notification, meetingId: null }, { ...away, activeMeetingId: 'm-1' })).toBe(false)
  })

  it('thông báo đã đọc thì không hiện', () => {
    expect(shouldShowOsNotification({ ...notification, read: true }, away)).toBe(false)
  })
})
