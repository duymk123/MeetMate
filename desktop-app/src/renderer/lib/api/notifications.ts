import { z } from 'zod'
import { api } from './client'

// Endpoint notification-service renderer gọi (OpenAPI notification-service): UC-NOTI-01, UC-NOTI-03.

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

export interface NotificationPage {
  content: NotificationDto[]
  page: { size: number; number: number; totalElements: number; totalPages: number }
}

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
  list: (unreadOnly: boolean, page: number, signal?: AbortSignal) =>
    api<NotificationPage>('/notifications', { query: { unreadOnly, page, size: 20 }, signal }),
  markAllRead: () => api<{ updated: number }>('/notifications/read-all', { method: 'POST' }),
  preferences: () => api<PreferencesDto>('/notifications/preferences'),
  /** Chỉ gửi loại có thay đổi; response đủ mọi loại. */
  savePreferences: (items: PreferencesDto['items']) =>
    api<PreferencesDto>('/notifications/preferences', { method: 'PUT', body: { items } }),
  /** Gọi lặp vẫn 204. */
  markRead: (notificationId: string) =>
    api<void>(`/notifications/${encodeURIComponent(notificationId)}/read`, { method: 'POST' }),
}
