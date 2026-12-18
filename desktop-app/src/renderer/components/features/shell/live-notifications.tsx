import { useQueryClient, type QueryClient } from '@tanstack/react-query'
import { useEffect } from 'react'
import { useUnreadCount } from '@/hooks/use-unread-count'
import {
  notificationKeys,
  notificationSchema,
  notificationsApi,
  type NotificationDto,
  type PreferencesDto,
} from '@/lib/api/notifications'
import { notifyBridge, trayBridge } from '@/lib/desktop'
import { activeMeeting } from '@/lib/notifications/active-meeting'
import { shouldShowOsNotification } from '@/lib/notifications/os-notification'
import { realtime } from '@/lib/realtime/connection'

// Thông báo realtime suốt phiên (UC-NOTI-01 bước 2 đến 4): cộng số chưa đọc, đẩy số lên khay, hiện thông báo Windows
// khi cần. Nối lại STOMP thì lấy lại số chưa đọc và danh sách qua REST (ngoại lệ "mất kết nối STOMP").

const NOTIFICATION_QUEUE = '/user/queue/notifications'
const PREFERENCES_STALE_MS = 5 * 60_000

async function loadPreferences(queryClient: QueryClient): Promise<PreferencesDto | null> {
  try {
    return await queryClient.fetchQuery({
      queryKey: notificationKeys.preferences,
      queryFn: notificationsApi.preferences,
      staleTime: PREFERENCES_STALE_MS,
    })
  } catch {
    return null
  }
}

async function showIfNeeded(queryClient: QueryClient, notification: NotificationDto): Promise<void> {
  const context = { windowFocused: document.hasFocus(), activeMeetingId: activeMeeting.get(), preferences: null }
  // Cửa sổ đang được chọn, A3: không cần tải tùy chọn.
  if (!shouldShowOsNotification(notification, context)) return
  const preferences = await loadPreferences(queryClient)
  if (!shouldShowOsNotification(notification, { ...context, preferences })) return
  await notifyBridge()?.show({
    notificationId: notification.notificationId,
    title: notification.title,
    body: notification.body,
    deepLink: notification.link,
  })
}

/** Đặt một lần trong AppLayout. Không vẽ gì. */
export function LiveNotifications() {
  const queryClient = useQueryClient()
  const unread = useUnreadCount()

  useEffect(() => {
    if (unread !== undefined) void trayBridge()?.setUnread({ count: unread })
  }, [unread])

  useEffect(() => {
    const resync = (): void => {
      void queryClient.invalidateQueries({ queryKey: notificationKeys.unreadCount })
      void queryClient.invalidateQueries({ queryKey: notificationKeys.lists })
    }
    return realtime.subscribe(
      NOTIFICATION_QUEUE,
      (payload) => {
        const parsed = notificationSchema.safeParse(payload)
        if (!parsed.success) return
        const notification = parsed.data
        if (!notification.read) {
          // Chưa tải được số chưa đọc thì giữ nguyên, lần tải sau có số đúng.
          queryClient.setQueryData<{ unread: number }>(notificationKeys.unreadCount, (current) =>
            typeof current?.unread === 'number' ? { unread: current.unread + 1 } : current,
          )
        }
        void queryClient.invalidateQueries({ queryKey: notificationKeys.lists })
        void showIfNeeded(queryClient, notification)
      },
      { onResync: resync },
    )
  }, [queryClient])

  return null
}
