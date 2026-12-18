import { useQuery } from '@tanstack/react-query'
import { notificationKeys, notificationsApi } from '@/lib/api/notifications'

/**
 * Số thông báo chưa đọc cho biểu tượng chuông (UC-NOTI-01 bước 3). Cache được components/features/shell/
 * live-notifications.tsx cộng khi có thông báo mới và gọi lại khi nối lại STOMP. `undefined` khi chưa tải được.
 */
export function useUnreadCount(): number | undefined {
  const query = useQuery({
    queryKey: notificationKeys.unreadCount,
    queryFn: notificationsApi.unreadCount,
    select: (data) => (typeof data?.unread === 'number' ? data.unread : undefined),
  })
  return query.data
}
