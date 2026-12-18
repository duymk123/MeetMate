import type { Role, SessionUser } from '@/types'
import { api } from './client'

// Endpoint auth-service renderer gọi (OpenAPI auth-service). Đăng nhập, làm mới, đăng xuất đi qua main (C08).

/** UserProfile trong OpenAPI auth-service. */
export interface UserProfileDto {
  userId: string
  email: string
  fullName: string
  displayName: string
  avatarUrl?: string | null
  roles: string[]
  createdAt?: string
  version: number
}

export const authApi = {
  me: () => api<UserProfileDto>('/me'),
}

const ROLES: readonly string[] = ['USER', 'ADMIN'] satisfies Role[]

function isRole(value: string): value is Role {
  return ROLES.includes(value)
}

/** Hồ sơ từ `GET /me` thành người dùng của phiên. Vai trò lạ bị bỏ qua. */
export function toSessionUser(profile: UserProfileDto): SessionUser {
  return {
    userId: profile.userId,
    email: profile.email,
    displayName: profile.displayName,
    avatarUrl: profile.avatarUrl ?? null,
    roles: profile.roles.filter(isRole),
  }
}
