import { useQueryClient } from '@tanstack/react-query'
import { useEffect } from 'react'
import { Outlet, useNavigate } from 'react-router'
import { notificationKeys, notificationsApi } from '@/lib/api/notifications'
import { session } from '@/lib/auth/session'
import { onPendingLink, takePendingLink } from '@/lib/deep-links'

/** Chỉ đường dẫn nội bộ; main đã kiểm theo bảng deep link của desktop.md, đây là lớp kiểm thứ hai. */
function isAppPath(path: string): boolean {
  return path.startsWith('/') && !path.startsWith('//')
}

/**
 * Route gốc: mở link main gửi qua `link:open`. Chưa đăng nhập thì guard đưa về SCR-01 và mở lại sau khi đăng nhập.
 * Mở từ thông báo Windows thì đánh dấu đã đọc (UC-NOTI-01 bước 5). Màn hình đích vẫn gọi REST kiểm quyền.
 */
export function RootLayout() {
  const navigate = useNavigate()
  const queryClient = useQueryClient()

  useEffect(() => {
    const open = (): void => {
      const link = takePendingLink()
      if (!link || !isAppPath(link.path)) return
      void navigate(link.path)
      if (!link.notificationId || session.get().status !== 'authenticated') return
      notificationsApi
        .markRead(link.notificationId)
        .then(() => {
          void queryClient.invalidateQueries({ queryKey: notificationKeys.unreadCount })
          void queryClient.invalidateQueries({ queryKey: notificationKeys.lists })
        })
        .catch(() => undefined)
    }
    open()
    return onPendingLink(open)
  }, [navigate, queryClient])

  return <Outlet />
}
