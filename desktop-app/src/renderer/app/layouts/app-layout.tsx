import { cn } from 'cn'
import { NavLink, Outlet } from 'react-router'
import { navItems, visibleNavItems } from '@/app/nav'
import { MonitorIndicator } from '@/components/features/focus/monitor-indicator'
import { AccountMenu } from '@/components/features/shell/account-menu'
import { LiveNotifications } from '@/components/features/shell/live-notifications'
import { useSession } from '@/hooks/use-api'
import { isDevUser } from '@/lib/auth/dev-users'

/** Khung của màn hình sau đăng nhập: thanh bên, đầu trang, vùng nội dung. */
export function AppLayout() {
  const state = useSession()
  const user = state.status === 'authenticated' ? state.user : null
  const items = visibleNavItems(navItems, user?.roles ?? [])
  // Tài khoản giả ở bản dev không có token nên không có kết nối realtime (lib/realtime/connection.ts).
  const live = user !== null && !(import.meta.env.DEV && isDevUser(user))

  return (
    <div className="flex h-screen">
      {live && <LiveNotifications />}
      <aside className="flex w-60 shrink-0 flex-col border-r bg-sidebar text-sidebar-foreground">
        <div className="px-5 py-4 text-lg font-semibold tracking-tight">MeetMate</div>
        <nav aria-label="Điều hướng chính" className="flex-1 space-y-1 px-3">
          {items.map((item) => (
            <NavLink
              key={item.to}
              to={item.to}
              className={({ isActive }) =>
                cn(
                  'flex items-center gap-3 rounded-md px-3 py-2 text-sm font-medium transition-colors',
                  isActive
                    ? 'bg-sidebar-accent text-sidebar-accent-foreground'
                    : 'text-sidebar-foreground/80 hover:bg-sidebar-accent/60',
                )
              }
            >
              <item.icon className="size-4" aria-hidden />
              {item.label}
            </NavLink>
          ))}
        </nav>
      </aside>
      <div className="flex min-w-0 flex-1 flex-col">
        {/* Hỏi lại khi đang trong cuộc họp LIVE (UC-AUTH-03 A1) thêm khi có phòng họp trực tiếp. */}
        <header className="flex h-14 shrink-0 items-center justify-end gap-3 border-b px-6">
          {user && <MonitorIndicator />}
          {user && <AccountMenu user={user} />}
        </header>
        <main className="flex-1 overflow-y-auto p-6">
          <Outlet />
        </main>
      </div>
    </div>
  )
}
