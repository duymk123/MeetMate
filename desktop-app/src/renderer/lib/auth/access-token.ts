import type { AccessToken } from '@shared/ipc'
import { authBridge, unwrapIpc } from './bridge'

// C08: renderer chỉ giữ access token trong bộ nhớ, không localStorage hay sessionStorage.
// Main tự làm mới trước khi hết hạn 60 giây và đẩy token mới qua `auth:token-refreshed`.
// Còn dưới 15 giây mà chưa có token mới (máy vừa thức dậy, timer trễ) thì hỏi main (mục 17.2 COMMON-ARCHITECTURE).
const RENEW_BEFORE_EXPIRY_MS = 15_000

let current: { value: string; expiresAt: number } | null = null
let pending: Promise<string | null> | null = null

export function setAccessToken(token: AccessToken | null): void {
  current = token ? { value: token.accessToken, expiresAt: Date.now() + token.expiresIn * 1000 } : null
}

export function clearAccessToken(): void {
  current = null
}

/**
 * Hỏi main token mới nhất: sau 401 hoặc khi token sắp hết hạn. Nhiều lời gọi cùng lúc dùng chung một IPC.
 * `null` khi không có phiên. Ném ApiError (NETWORK_ERROR...) khi main không làm mới được.
 */
export function renewAccessToken(): Promise<string | null> {
  const bridge = authBridge()
  if (!bridge) return Promise.resolve(null)
  pending ??= bridge
    .accessToken()
    .then((result) => {
      setAccessToken(unwrapIpc(result))
      return current?.value ?? null
    })
    .finally(() => {
      pending = null
    })
  return pending
}

/** Token để gắn header Authorization. */
export async function getAccessToken(): Promise<string | null> {
  if (current && current.expiresAt - Date.now() > RENEW_BEFORE_EXPIRY_MS) return current.value
  return renewAccessToken()
}
