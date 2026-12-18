import { cn } from 'cn'
import { NavLink, Outlet } from 'react-router'
import { navItems, visibleNavItems } from '@/app/nav'
import { Button } from '@/components/ui/button'
import { useAction, useSession } from '@/hooks/use-api'
import { logout } from '@/lib/auth/session-actions'

/** Khung của màn hình sau đăng nhập: thanh bên, đầu trang, vùng nội dung. */
export function AppLayout() {
  const state = useSession()
  const user = state.status === 'authenticated' ? state.user : null
  const items = visibleNavItems(navItems, user?.roles ?? [])
  const { busy, run } = useAction()

  return (
    <div className="flex h-screen">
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
        {/* Nút đăng xuất tạm của NEN-DESK-02. Minh thay bằng menu tài khoản, kèm hỏi lại khi đang họp (UC-AUTH-03 A1). */}
        <header className="flex h-14 shrink-0 items-center justify-end gap-3 border-b px-6">
          {user && <span className="text-sm font-medium">{user.displayName}</span>}
          <Button variant="ghost" size="sm" disabled={busy} onClick={() => void run(logout)}>
            Đăng xuất
          </Button>
        </header>
        <main className="flex-1 overflow-y-auto p-6">
          <Outlet />
        </main>
      </div>
    </div>
  )
}
