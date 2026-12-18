import { ChevronDown, LogOut } from 'lucide-react'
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
 * Menu tài khoản ở đầu trang (UC-AUTH-03). Đăng xuất không lỗi: mất mạng vẫn xóa phiên trên máy (E1), main gọi
 * auth-service rồi renderer về SCR-01 và xóa cache.
 */
export function AccountMenu({ user }: { user: SessionUser }) {
  const { busy, run } = useAction()
  return (
    <DropdownMenu>
      <DropdownMenuTrigger asChild>
        <Button variant="ghost" size="sm" className="gap-2" aria-label={`Tài khoản ${user.displayName}`}>
          <span
            aria-hidden
            className="flex size-7 items-center justify-center rounded-full bg-primary text-xs font-semibold text-primary-foreground"
          >
            {initials(user.displayName)}
          </span>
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
        <DropdownMenuItem disabled={busy} onSelect={() => void run(logout)}>
          <LogOut aria-hidden />
          Đăng xuất
        </DropdownMenuItem>
      </DropdownMenuContent>
    </DropdownMenu>
  )
}
