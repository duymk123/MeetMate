import { cn } from 'cn'
import { NavLink, Outlet } from 'react-router'
import { navItems, visibleNavItems } from '@/app/nav'
import { Button } from '@/components/ui/button'
import { useSession } from '@/hooks/use-api'
import { isDevUser } from '@/lib/auth/dev-users'
import { session } from '@/lib/auth/session'

/** Khung của màn hình sau đăng nhập: thanh bên, đầu trang, vùng nội dung. */
export function AppLayout() {
  const state = useSession()
  const user = state.status === 'authenticated' ? state.user : null
  const items = visibleNavItems(navItems, user?.roles ?? [])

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
        {/* Menu tài khoản và nút đăng xuất (UC-AUTH-03) gắn vào đây ở NEN-DESK-02. */}
        <header className="flex h-14 shrink-0 items-center justify-end gap-3 border-b px-6">
          {user && <span className="text-sm font-medium">{user.displayName}</span>}
          {import.meta.env.DEV && user && isDevUser(user) && (
            <Button variant="ghost" size="sm" onClick={() => session.setAnonymous()}>
              Thoát tài khoản dev
            </Button>
          )}
        </header>
        <main className="flex-1 overflow-y-auto p-6">
          <Outlet />
        </main>
      </div>
    </div>
  )
}
