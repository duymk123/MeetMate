import { hasRole, session, type SessionState } from '@/lib/auth/session'
import { useStore } from '@/lib/store'
import type { Role } from '@/types'

// Hook dùng chung của renderer (mục 17.3 COMMON-ARCHITECTURE).
// NEN-DESK-02 thêm `useAction` chống bấm đúp và các hook TanStack Query gọi lib/api.

export function useSession(): SessionState {
  return useStore(session)
}

/** Chỉ để ẩn menu, nút theo vai trò. Backend mới quyết định quyền. */
export function useHasRole(role: Role): boolean {
  return hasRole(useSession(), role)
}
