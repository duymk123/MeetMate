import type { SessionUser } from '@/types'

// Tài khoản giả cho nút "Vào khung" trên SCR-01 giữ chỗ, chỉ dùng ở bản dev để dựng màn hình
// khi auth-service chưa chạy. Mọi chỗ dùng phải nằm trong nhánh `import.meta.env.DEV` để bản build bỏ đi.

export const DEV_USERS = {
  user: {
    userId: '00000000-0000-4000-8000-000000000001',
    email: 'user@dev.meetmate.local',
    displayName: 'Người dùng dev',
    avatarUrl: null,
    roles: ['USER'],
  },
  admin: {
    userId: '00000000-0000-4000-8000-000000000002',
    email: 'admin@dev.meetmate.local',
    displayName: 'Admin dev',
    avatarUrl: null,
    roles: ['USER', 'ADMIN'],
  },
} satisfies Record<string, SessionUser>

export function isDevUser(user: SessionUser): boolean {
  return Object.values(DEV_USERS).some((devUser) => devUser.userId === user.userId)
}
