import { CalendarDays, Focus, ListChecks, Settings, Users, type LucideIcon } from 'lucide-react'
import type { Role } from '@/types'

// Menu thanh bên của AppLayout. Thêm mục khi màn hình chính của một miền đã có route (xem AGENTS.md).

export interface NavItem {
  to: string
  label: string
  icon: LucideIcon
  /** Mã màn hình trong docs/use-cases/README.md. */
  screen: string
  /** Bỏ trống: mọi người đã đăng nhập đều thấy. Ẩn theo vai trò chỉ để UX. */
  roles?: Role[]
}

export const navItems: NavItem[] = [
  { to: '/meetings', label: 'Cuộc họp', icon: CalendarDays, screen: 'SCR-08' },
  { to: '/tasks', label: 'Công việc', icon: ListChecks, screen: 'SCR-15' },
  { to: '/teams', label: 'Nhóm', icon: Users, screen: 'SCR-05' },
  { to: '/focus/me', label: 'Tập trung của tôi', icon: Focus, screen: 'SCR-17' },
  { to: '/admin', label: 'Quản trị', icon: Settings, screen: 'SCR-19', roles: ['ADMIN'] },
]

export function visibleNavItems(items: NavItem[], roles: Role[]): NavItem[] {
  return items.filter((item) => !item.roles || item.roles.some((role) => roles.includes(role)))
}
