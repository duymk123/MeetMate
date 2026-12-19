import type { NotificationDto, PreferencesDto } from '@/lib/api/notifications'

// Khi nào hiện thông báo Windows cho một thông báo mới (UC-NOTI-01 bước 4, A3; dòng "Thông báo Windows" của desktop.md).

export interface OsNotificationContext {
  /** Cửa sổ MeetMate đang được chọn: người dùng thấy ngay trong app. */
  windowFocused: boolean
  activeMeetingId: string | null
  /** `null` khi chưa tải được tùy chọn: vẫn hiện, như mặc định của đa số loại. */
  preferences: PreferencesDto | null
}

export function shouldShowOsNotification(notification: NotificationDto, context: OsNotificationContext): boolean {
  if (notification.read || context.windowFocused) return false
  // A3: đang họp thì chỉ báo loại liên quan cuộc họp đó, các loại khác chỉ tăng số chưa đọc.
  if (context.activeMeetingId !== null && notification.meetingId !== context.activeMeetingId) return false
  const preference = context.preferences?.items.find((item) => item.type === notification.type)
  return preference?.osNotification ?? true
}
