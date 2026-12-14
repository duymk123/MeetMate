import { createStore } from '@/lib/store'
import type { Role, SessionUser } from '@/types'

// Trạng thái phiên đăng nhập trong renderer. Access token không nằm ở đây.
// NEN-DESK-02 nối store này với main: khởi đầu `loading`, gọi `auth:access-token`, rồi `GET /me`
// (mục "Phiên đăng nhập" của desktop.md). Khung hiện tại khởi đầu `anonymous`.

export type SessionState =
  | { status: 'loading'; user: null }
  | { status: 'anonymous'; user: null }
  | { status: 'authenticated'; user: SessionUser }

const store = createStore<SessionState>({ status: 'anonymous', user: null })

export const session = {
  get: store.get,
  subscribe: store.subscribe,
  setAuthenticated(user: SessionUser): void {
    store.set({ status: 'authenticated', user })
  },
  setAnonymous(): void {
    store.set({ status: 'anonymous', user: null })
  },
}

export function hasRole(state: SessionState, role: Role): boolean {
  return state.status === 'authenticated' && state.user.roles.includes(role)
}
