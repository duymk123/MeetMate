import { cn } from 'cn'
import { NavLink, Outlet } from 'react-router'
import { navItems, visibleNavItems } from '@/app/nav'
import { FocusNudges } from '@/components/features/focus/focus-nudges'
import { MonitorIndicator } from '@/components/features/focus/monitor-indicator'
import { AccountMenu } from '@/components/features/shell/account-menu'
import { Brand } from '@/components/features/shell/brand'
import { LiveNotifications } from '@/components/features/shell/live-notifications'
import { NotificationBell } from '@/components/features/shell/notification-bell'
import { RoomIndicator } from '@/components/features/shell/room-indicator'
import { useSession } from '@/hooks/use-api'
import { focusMonitor } from '@/lib/focus/monitor'
import { useStore } from '@/lib/store'

/** Khung của màn hình sau đăng nhập: thanh bên (bìa vở), đầu trang, vùng nội dung. */
export function AppLayout() {
  const state = useSession()
  const user = state.status === 'authenticated' ? state.user : null
  const monitoring = useStore(focusMonitor.state).status !== 'off'
  const items = visibleNavItems(navItems, user?.roles ?? [])

  return (
    <div className="flex h-screen">
      {user && <LiveNotifications />}
      <aside className="flex w-56 shrink-0 flex-col bg-sidebar text-sidebar-foreground">
        <Brand className="h-16 px-5 text-sidebar-primary" />
        <nav aria-label="Điều hướng chính" className="flex-1 space-y-1 pt-2 pl-3">
          {items.map((item) => (
            <NavLink
              key={item.to}
              to={item.to}
              className={({ isActive }) =>
                cn(
                  'flex items-center gap-3 rounded-l-md px-3 py-2.5 text-sm font-medium outline-none focus-visible:ring-[3px] focus-visible:ring-sidebar-ring',
                  // Mục đang mở là nhãn trang: cùng màu giấy, dính liền vùng nội dung.
                  isActive
                    ? 'bg-background text-primary'
                    : 'mr-3 rounded-r-md transition-colors hover:bg-sidebar-accent hover:text-sidebar-accent-foreground',
                )
              }
            >
              <item.icon className="size-[1.125rem]" aria-hidden />
              {item.label}
            </NavLink>
          ))}
        </nav>
      </aside>
      <div className="flex min-w-0 flex-1 flex-col">
        {user && monitoring && <FocusNudges onListening={() => focusMonitor.confirmListening()} />}
        <header className="flex h-14 shrink-0 items-center justify-end gap-2 px-6">
          {user && <RoomIndicator />}
          {user && <MonitorIndicator />}
          {user && <NotificationBell />}
          {user && <AccountMenu user={user} />}
        </header>
        {/* relative: ô nhập ẩn của Radix nằm trong vùng cuộn này, không kéo dài cả trang. */}
        <main className="relative flex-1 overflow-y-auto px-8 pt-2 pb-10">
          <div className="mx-auto w-full max-w-6xl">
            <Outlet />
          </div>
        </main>
      </div>
    </div>
  )
}
