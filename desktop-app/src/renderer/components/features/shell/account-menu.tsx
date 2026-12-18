import { ChevronDown, LogOut, UserRound } from 'lucide-react'
import { useNavigate } from 'react-router'
import { Button } from '@/components/ui/button'
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuLabel,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu'
import { useAction } from '@/hooks/use-api'
import { logout } from '@/lib/auth/session-actions'
import { initials } from '@/lib/initials'
import type { SessionUser } from '@/types'

/**
 * Menu tài khoản ở đầu trang: mở SCR-04 (UC-AUTH-05) và đăng xuất (UC-AUTH-03). Đăng xuất không lỗi: mất mạng vẫn
 * xóa phiên trên máy (E1), main gọi auth-service rồi renderer về SCR-01 và xóa cache.
 */
export function AccountMenu({ user }: { user: SessionUser }) {
  const { busy, run } = useAction()
  const navigate = useNavigate()
  return (
    <DropdownMenu>
      <DropdownMenuTrigger asChild>
        <Button variant="ghost" size="sm" className="gap-2" aria-label={`Tài khoản ${user.displayName}`}>
          {user.avatarUrl ? (
            <img src={user.avatarUrl} alt="" aria-hidden className="size-7 rounded-full object-cover" />
          ) : (
            <span
              aria-hidden
              className="flex size-7 items-center justify-center rounded-full bg-primary text-xs font-semibold text-primary-foreground"
            >
              {initials(user.displayName)}
            </span>
          )}
          <span className="text-sm font-medium">{user.displayName}</span>
          <ChevronDown className="size-4" aria-hidden />
        </Button>
      </DropdownMenuTrigger>
      <DropdownMenuContent align="end" className="w-60">
        <DropdownMenuLabel className="space-y-0.5">
          <p className="truncate">{user.displayName}</p>
          <p className="truncate text-xs font-normal text-muted-foreground">{user.email}</p>
        </DropdownMenuLabel>
        <DropdownMenuSeparator />
        <DropdownMenuItem onSelect={() => void navigate('/settings/profile')}>
          <UserRound aria-hidden />
          Hồ sơ
        </DropdownMenuItem>
        <DropdownMenuItem disabled={busy} onSelect={() => void run(logout)}>
          <LogOut aria-hidden />
          Đăng xuất
        </DropdownMenuItem>
      </DropdownMenuContent>
    </DropdownMenu>
  )
}
