import { z } from 'zod'
import { api } from './client'

// Endpoint notification-service renderer gọi (OpenAPI notification-service). Danh sách thông báo và tab cài đặt của
// SCR-18 (UC-NOTI-01 A1, UC-NOTI-03) thêm vào file này cùng màn hình.

/** Notification trong OpenAPI, cũng là payload của `/user/queue/notifications`. Kiểm dạng vì đến từ mạng. */
export const notificationSchema = z.looseObject({
  notificationId: z.string(),
  type: z.string(),
  title: z.string(),
  body: z.string(),
  link: z.string(),
  teamId: z.string().nullish(),
  meetingId: z.string().nullish(),
  taskId: z.string().nullish(),
  read: z.boolean(),
  createdAt: z.string(),
})
export type NotificationDto = z.infer<typeof notificationSchema>

/** Preferences: kênh nhận theo từng loại. */
export interface PreferencesDto {
  items: { type: string; email: boolean; osNotification: boolean }[]
}

/** Khóa cache. Danh sách của SCR-18 đặt dưới `notificationKeys.lists` để tự làm mới khi có thông báo mới. */
export const notificationKeys = {
  all: ['notifications'] as const,
  lists: ['notifications', 'list'] as const,
  unreadCount: ['notifications', 'unread-count'] as const,
  preferences: ['notifications', 'preferences'] as const,
}

export const notificationsApi = {
  unreadCount: () => api<{ unread: number }>('/notifications/unread-count'),
  preferences: () => api<PreferencesDto>('/notifications/preferences'),
  /** Gọi lặp vẫn 204. */
  markRead: (notificationId: string) =>
    api<void>(`/notifications/${encodeURIComponent(notificationId)}/read`, { method: 'POST' }),
}
