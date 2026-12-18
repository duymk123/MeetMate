import { getAccessToken, renewAccessToken } from '@/lib/auth/access-token'
import { authBridge } from '@/lib/auth/bridge'
import { isDevUser } from '@/lib/auth/dev-users'
import { session } from '@/lib/auth/session'
import { createRealtime } from './realtime'

// Kết nối realtime của app: mở sau đăng nhập, đóng khi đăng xuất, nối lại khi main có token mới
// (bảng "Realtime" và dòng "Sau khi có token mới" của desktop.md).

function realtimeUrl(): string {
  return `${import.meta.env.VITE_WS_BASE_URL.replace(/\/+$/, '')}/ws/realtime`
}

/** Kết nối STOMP dùng chung. Màn hình gọi `realtime.subscribe(...)`, không tự mở WebSocket. */
export const realtime = createRealtime({ url: realtimeUrl, getToken: getAccessToken, renewToken: renewAccessToken })

let bound = false

/** Gọi một lần ở main.tsx. */
export function bindRealtimeToSession(): void {
  if (bound) return
  bound = true
  const apply = (): void => {
    const state = session.get()
    if (state.status === 'anonymous') {
      void realtime.stop()
      return
    }
    if (state.status !== 'authenticated') return
    // Tài khoản giả ở bản dev không có token, gọi mock REST thôi.
    if (import.meta.env.DEV && isDevUser(state.user)) return
    realtime.start()
  }
  session.subscribe(apply)
  apply()
  authBridge()?.onTokenRefreshed(() => realtime.reconnect())
}
