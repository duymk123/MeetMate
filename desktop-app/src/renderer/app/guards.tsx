import { Navigate, Outlet, useLocation } from 'react-router'
import { SessionPending } from '@/components/features/shell/session-pending'
import { useSession } from '@/hooks/use-api'
import { hasRole } from '@/lib/auth/session'
import type { Role } from '@/types'

// Chặn route theo phiên và vai trò chỉ để UX; backend mới quyết định quyền (mục 17.5 COMMON-ARCHITECTURE).

/** Chỉ đường dẫn nội bộ của app, để state.from không đưa người dùng tới chỗ lạ. */
function safeRedirectPath(value: unknown): string {
  return typeof value === 'string' && value.startsWith('/') && !value.startsWith('//') ? value : '/'
}

/** Chưa đăng nhập thì về SCR-01, giữ đường dẫn đang mở để quay lại sau khi đăng nhập. */
export function RequireAuth() {
  const state = useSession()
  const location = useLocation()
  if (state.status === 'loading') return <SessionPending error={state.error} />
  if (state.status === 'anonymous') {
    return <Navigate to="/login" replace state={{ from: `${location.pathname}${location.search}` }} />
  }
  return <Outlet />
}

/** Màn hình khách (SCR-01 đến SCR-03). Đã đăng nhập thì quay lại trang định mở, mặc định trang chính. */
export function GuestOnly() {
  const state = useSession()
  const location = useLocation()
  if (state.status === 'loading') return <SessionPending error={state.error} />
  if (state.status === 'authenticated') {
    const from: unknown = (location.state as { from?: unknown } | null)?.from
    return <Navigate to={safeRedirectPath(from)} replace />
  }
  return <Outlet />
}

/** Route chỉ cho một vai trò, ví dụ SCR-19 cho ADMIN. Không đủ vai trò thì về trang chính. */
export function RequireRole({ role }: { role: Role }) {
  const state = useSession()
  if (!hasRole(state, role)) return <Navigate to="/" replace />
  return <Outlet />
}
