import { ChevronDown, LogOut, UserRound } from 'lucide-react'
import { useState } from 'react'
import { useNavigate } from 'react-router'
import { ConfirmDialog } from '@/components/features/shell/confirm-dialog'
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
import { currentRoom, leaveRoom } from '@/lib/meeting/room'
import type { SessionUser } from '@/types'

/**
 * Menu tài khoản ở đầu trang: mở SCR-04 (UC-AUTH-05) và đăng xuất (UC-AUTH-03). Đăng xuất không lỗi: mất mạng vẫn
 * xóa phiên trên máy (E1), main gọi auth-service rồi renderer về SCR-01 và xóa cache.
 */
export function AccountMenu({ user }: { user: SessionUser }) {
  const { busy, run } = useAction()
  const navigate = useNavigate()
  const [asking, setAsking] = useState(false)

  function signOut() {
    // UC-AUTH-03 A1: đang họp thì hỏi lại, đồng ý thì rời phòng rồi đăng xuất. Mất mạng vẫn đăng xuất (E1).
    if (currentRoom.get()) return setAsking(true)
    void run(logout)
  }
  const leaveAndSignOut = () => run(async () => {
    const room = currentRoom.get()
    if (room) await leaveRoom(room.meetingId).catch(() => undefined)
    await logout()
  })

  return (
    <>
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
        <DropdownMenuItem disabled={busy} onSelect={signOut}>
          <LogOut aria-hidden />
          Đăng xuất
        </DropdownMenuItem>
      </DropdownMenuContent>
    </DropdownMenu>
    <ConfirmDialog
      open={asking}
      title="Bạn đang trong cuộc họp"
      description="Đăng xuất sẽ đưa bạn ra khỏi phòng, ngừng gửi âm thanh và ngừng giám sát."
      confirmLabel="Rời phòng và đăng xuất"
      cancelLabel="Ở lại"
      destructive
      busy={busy}
      onConfirm={() => void leaveAndSignOut()}
      onClose={() => setAsking(false)}
    />
    </>
  )
}
