import { createStore } from '@/lib/store'
import type { Role, SessionUser } from '@/types'

// Trạng thái phiên đăng nhập trong renderer. Access token không nằm ở đây (lib/auth/access-token.ts).
// Khởi đầu `loading`; lib/auth/session-actions.ts hỏi main rồi gọi `GET /me` (mục "Phiên đăng nhập" của desktop.md).

export type SessionState =
  /** `error` có giá trị khi mở app mà không làm mới được phiên (mất mạng): hiện nút thử lại. */
  | { status: 'loading'; user: null; error: string | null }
  | { status: 'anonymous'; user: null }
  | { status: 'authenticated'; user: SessionUser }

const store = createStore<SessionState>({ status: 'loading', user: null, error: null })

export const session = {
  get: store.get,
  subscribe: store.subscribe,
  setLoading(error: string | null = null): void {
    store.set({ status: 'loading', user: null, error })
  },
  setAuthenticated(user: SessionUser): void {
    store.set({ status: 'authenticated', user })
  },
  setAnonymous(): void {
    if (store.get().status === 'anonymous') return
    store.set({ status: 'anonymous', user: null })
  },
}

export function hasRole(state: SessionState, role: Role): boolean {
  return state.status === 'authenticated' && state.user.roles.includes(role)
}
