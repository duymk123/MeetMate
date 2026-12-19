import type { LoginParams, LoginResult, MeetmateAuthApi, RegisterParams } from '@shared/ipc'
import { authApi, toSessionUser } from '@/lib/api/auth'
import { ApiError } from '@/lib/api/errors'
import { clearAccessToken, setAccessToken } from './access-token'
import { authBridge, unwrapIpc } from './bridge'
import { session } from './session'

// Mở app, đăng nhập, đăng ký, đăng xuất ở renderer (UC-AUTH-01 đến UC-AUTH-03, mục "Phiên đăng nhập" của desktop.md).
// Main giữ refresh token và gọi /auth/desktop/*, /auth/register; renderer giữ access token trong bộ nhớ và gọi `GET /me`.

export const SESSION_NOT_SAVED_MESSAGE = 'Máy này không lưu được phiên đăng nhập.'

let listening = false
let booting: Promise<void> | null = null

function listenToMain(bridge: MeetmateAuthApi): void {
  if (listening) return
  listening = true
  bridge.onTokenRefreshed((token) => {
    setAccessToken(token)
    // Mở app lúc mất mạng: main tự thử lại, làm mới được thì vào app luôn.
    const state = session.get()
    if (state.status === 'loading' && state.error) void bootstrapSession()
  })
  bridge.onSessionEnded(() => {
    // REFRESH_FAILED, ACCOUNT_DISABLED, LOGGED_OUT: về SCR-01, providers.tsx xóa cache.
    clearAccessToken()
    session.setAnonymous()
  })
}

async function loadSession(bridge: MeetmateAuthApi): Promise<void> {
  session.setLoading()
  try {
    const token = unwrapIpc(await bridge.accessToken())
    if (!token) {
      session.setAnonymous()
      return
    }
    setAccessToken(token)
    session.setAuthenticated(toSessionUser(await authApi.me()))
  } catch (error) {
    // 401 ở `/me` thì api client đã đưa về SCR-01.
    if (session.get().status === 'anonymous') return
    session.setLoading(error instanceof Error ? error.message : 'Không kết nối được máy chủ.')
  }
}

/** Gọi một lần khi mở app, và từ nút "Thử lại" khi chưa kết nối được (UC-AUTH-02 A1). */
export function bootstrapSession(): Promise<void> {
  const bridge = authBridge()
  if (!bridge) {
    // Ngoài Electron (test, trình duyệt) không có phiên thật.
    session.setAnonymous()
    return Promise.resolve()
  }
  listenToMain(bridge)
  booting ??= loadSession(bridge).finally(() => {
    booting = null
  })
  return booting
}

export interface LoginOutcome {
  /** Có câu này thì màn hình đăng nhập báo cho người dùng (UC-AUTH-02 E4). */
  warning: string | null
}

/**
 * Đăng nhập cho SCR-01 (UC-AUTH-02). Ném ApiError: INVALID_CREDENTIALS, ACCOUNT_TEMPORARILY_LOCKED
 * (kèm `retryAfterSeconds`), ACCOUNT_DISABLED, IDENTITY_PROVIDER_UNAVAILABLE, VALIDATION_ERROR, NETWORK_ERROR.
 * Thành công thì phiên chuyển `authenticated`, guard tự mở trang định vào.
 */
export async function login(params: LoginParams): Promise<LoginOutcome> {
  const bridge = requireBridge()
  const result = unwrapIpc(await bridge.login(params))
  await enter(bridge, result)
  return { warning: params.remember && !result.persisted ? SESSION_NOT_SAVED_MESSAGE : null }
}

/**
 * Bước cuối của SCR-02 (UC-AUTH-01 bước 7 đến 9): main gọi /auth/register và giữ phiên. Ném ApiError:
 * VERIFICATION_EXPIRED, WEAK_PASSWORD, EMAIL_ALREADY_REGISTERED, IDENTITY_PROVIDER_UNAVAILABLE, VALIDATION_ERROR,
 * NETWORK_ERROR. Thành công thì phiên chuyển `authenticated`, guard mở SCR-05.
 */
export async function register(params: RegisterParams): Promise<LoginOutcome> {
  const bridge = requireBridge()
  const result = unwrapIpc(await bridge.register(params))
  await enter(bridge, result)
  return { warning: result.persisted ? null : SESSION_NOT_SAVED_MESSAGE }
}

function requireBridge(): MeetmateAuthApi {
  const bridge = authBridge()
  if (!bridge) throw new ApiError({ code: 'INTERNAL_ERROR', status: 0 })
  listenToMain(bridge)
  return bridge
}

/** Có access token thì lấy hồ sơ rồi vào app. */
async function enter(bridge: MeetmateAuthApi, token: LoginResult): Promise<void> {
  setAccessToken(token)
  try {
    session.setAuthenticated(toSessionUser(await authApi.me()))
  } catch (error) {
    // Chưa lấy được hồ sơ thì chưa vào app; xóa phiên vừa tạo để lần sau đăng nhập lại từ đầu.
    clearAccessToken()
    await bridge.logout()
    session.setAnonymous()
    throw error
  }
}

/** Đăng xuất (UC-AUTH-03). Không lỗi: mất mạng vẫn xóa phiên trên máy (E1). */
export async function logout(): Promise<void> {
  try {
    await authBridge()?.logout()
  } finally {
    clearAccessToken()
    session.setAnonymous()
  }
}
