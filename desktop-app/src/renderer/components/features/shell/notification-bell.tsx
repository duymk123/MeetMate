import { Bell } from 'lucide-react'
import { Link } from 'react-router'
import { Button } from '@/components/ui/button'
import { useUnreadCount } from '@/hooks/use-unread-count'

/** Chuông ở đầu trang, mở SCR-18 (UC-NOTI-01 bước 3). */
export function NotificationBell() {
  const unread = useUnreadCount() ?? 0
  return (
    <Button asChild variant="ghost" size="icon" className="relative">
      <Link to="/notifications" aria-label={unread > 0 ? `Thông báo, ${unread} chưa đọc` : 'Thông báo'}>
        <Bell aria-hidden />
        {unread > 0 && (
          <span aria-hidden className="absolute top-0.5 right-0.5 min-w-4 rounded-full bg-live px-1 text-center text-[0.65rem] leading-4 font-semibold text-white">
            {unread > 99 ? '99+' : unread}
          </span>
        )}
      </Link>
    </Button>
  )
}
