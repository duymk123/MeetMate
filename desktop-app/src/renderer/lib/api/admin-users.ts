import { api } from './client'
import type { ErrorMessages } from './errors'
import type { PageMeta } from './meetings'
import type { Role } from '@/types'

// Tab "Người dùng" của SCR-19 (UC-ADM-01). Chỉ ADMIN.

export type AdminUser = {
  userId: string
  email: string
  fullName: string
  displayName?: string
  status: 'ACTIVE' | 'DISABLED'
  roles: Role[]
  createdAt: string
  disabledAt?: string | null
  disabledReason?: string | null
}
export type AdminUserDetail = AdminUser & { lastLoginAt?: string | null }

const errorMessages: ErrorMessages = {
  NOT_FOUND: 'Không tìm thấy người dùng này.',
  CANNOT_DISABLE_SELF: 'Bạn không thể khóa tài khoản của chính mình.',
}

export const adminUserKeys = {
  all: ['admin', 'users'] as const,
  list: (filter: object) => ['admin', 'users', 'list', filter] as const,
  detail: (id: string) => ['admin', 'users', 'detail', id] as const,
}

const path = (id: string, action = '') => '/admin/users/' + encodeURIComponent(id) + action

export const adminUsersApi = {
  list: (filter: { q?: string; status?: AdminUser['status']; page: number }, signal?: AbortSignal) =>
    api<{ content: AdminUser[]; page: PageMeta }>('/admin/users', { query: { ...filter, size: 20 }, signal, errorMessages }),
  detail: (id: string, signal?: AbortSignal) => api<AdminUserDetail>(path(id), { signal, errorMessages }),
  disable: (id: string, reason: string) =>
    api<AdminUser>(path(id, '/disable'), { method: 'POST', body: { reason }, errorMessages }),
  enable: (id: string) => api<AdminUser>(path(id, '/enable'), { method: 'POST', errorMessages }),
}
