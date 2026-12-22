import { onTestFinished } from 'vitest'
import { clearAccessToken, setAccessToken } from '@/lib/auth/access-token'
import { session } from '@/lib/auth/session'
import type { SessionUser } from '@/types'

/** Người dùng mẫu cho test renderer. */
export const TEST_USERS = {
  user: {
    userId: '00000000-0000-4000-8000-000000000001',
    email: 'user@test.meetmate.local',
    displayName: 'Người dùng thử',
    avatarUrl: null,
    roles: ['USER'],
  },
  admin: {
    userId: '00000000-0000-4000-8000-000000000002',
    email: 'admin@test.meetmate.local',
    displayName: 'Admin thử',
    avatarUrl: null,
    roles: ['USER', 'ADMIN'],
  },
} satisfies Record<string, SessionUser>

/** Phiên đã đăng nhập kèm access token còn hạn, như sau khi đăng nhập thật. Token tự xóa khi test xong. */
export function signInAs(user: SessionUser): void {
  setAccessToken({ accessToken: 'test-access-token', expiresIn: 3600 })
  onTestFinished(clearAccessToken)
  session.setAuthenticated(user)
}
