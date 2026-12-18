// Phiên đăng nhập ở main process (C08, mục "Phiên đăng nhập" của desktop.md, UC-AUTH-02, UC-AUTH-03).
// Main giữ refresh token, tự làm mới access token trước khi hết hạn, renderer chỉ nhận access token.
// Mọi lần làm mới dùng chung một request: refresh token xoay vòng (BR-AUTH-06), gọi song song sẽ hỏng phiên.
// Không ghi token, mật khẩu ra log (P13).

import type { AccessToken, LoginParams, LoginResult, RegisterParams, SessionEndReason } from '../../shared/ipc'
import { AuthRequestError, type AuthClient, type DesktopTokens } from './auth-client'
import type { TokenStore } from './token-store'

export interface Timers {
  set(callback: () => void, ms: number): unknown
  clear(handle: unknown): void
}

const realTimers: Timers = {
  set: (callback, ms) => setTimeout(callback, ms),
  clear: (handle) => clearTimeout(handle as ReturnType<typeof setTimeout>),
}

export interface AuthManagerOptions {
  client: AuthClient
  store: TokenStore
  onTokenRefreshed(token: AccessToken): void
  onSessionEnded(reason: SessionEndReason): void
  /** Ghi cảnh báo không chứa token. */
  onWarning?(message: string): void
  now?: () => number
  timers?: Timers
  /** Làm mới trước khi access token hết hạn bao lâu (desktop.md: 60 giây). */
  refreshLeadMs?: number
  /** Chờ trước khi thử lại sau lỗi mạng hoặc server lỗi; lần cuối lặp lại. */
  retryDelaysMs?: readonly number[]
}

export interface AuthManager {
  /** Ném AuthRequestError với mã lỗi của OpenAPI khi đăng nhập thất bại. */
  login(params: LoginParams): Promise<LoginResult>
  /** Tạo tài khoản rồi giữ phiên như đăng nhập có "Giữ đăng nhập" (UC-AUTH-01 bước 9). Ném AuthRequestError. */
  register(params: RegisterParams): Promise<LoginResult>
  /** Access token còn hạn, làm mới khi cần. `null` khi không có phiên; ném lỗi khi không gọi được server. */
  getAccessToken(): Promise<AccessToken | null>
  /** Không ném lỗi: mất mạng vẫn xóa phiên trên máy (UC-AUTH-03 E1). */
  logout(): Promise<void>
  /** Đang có phiên trong bộ nhớ của main. Dùng cho menu khay; sai khi chưa đọc xong session.bin. */
  isSignedIn(): boolean
  dispose(): void
}

interface Session {
  refreshToken: string
  /** null khi vừa đọc phiên từ session.bin, chưa làm mới lần nào. */
  accessToken: string | null
  expiresAt: number
  lifetimeMs: number
  persisted: boolean
}

/** Token sống ngắn hơn hai lần thời gian làm mới trước thì làm mới ở nửa đời token. */
function leadFor(session: Session, refreshLeadMs: number): number {
  return Math.min(refreshLeadMs, session.lifetimeMs / 2)
}

/** 4xx (trừ 429) là refresh token không còn dùng được; mất mạng, 429, 5xx thì thử lại sau. */
function isPermanent(error: unknown): error is AuthRequestError {
  if (!(error instanceof AuthRequestError)) return false
  const { status } = error.details
  return status >= 400 && status < 500 && status !== 429
}

export function createAuthManager(options: AuthManagerOptions): AuthManager {
  const now = options.now ?? Date.now
  const timers = options.timers ?? realTimers
  const refreshLeadMs = options.refreshLeadMs ?? 60_000
  const retryDelaysMs = options.retryDelaysMs ?? [5_000, 10_000, 20_000, 30_000]
  const warn = (message: string): void => options.onWarning?.(message)

  let session: Session | null = null
  // Tăng mỗi lần đăng nhập, đăng xuất, kết thúc phiên: kết quả refresh của phiên cũ bị bỏ.
  let generation = 0
  let loaded: Promise<void> | null = null
  let refreshing: Promise<AccessToken | null> | null = null
  let timer: unknown = null
  let failures = 0

  function ensureLoaded(): Promise<void> {
    loaded ??= options.store
      .load()
      .then((refreshToken) => {
        if (refreshToken && !session) {
          session = { refreshToken, accessToken: null, expiresAt: 0, lifetimeMs: 0, persisted: true }
        }
      })
      .catch(() => warn('Không đọc được phiên đăng nhập đã lưu'))
    return loaded
  }

  function sessionFrom(tokens: DesktopTokens, persisted: boolean): Session {
    const lifetimeMs = tokens.expiresIn * 1000
    return {
      refreshToken: tokens.refreshToken,
      accessToken: tokens.accessToken,
      expiresAt: now() + lifetimeMs,
      lifetimeMs,
      persisted,
    }
  }

  function tokenOf(current: Session): AccessToken {
    return {
      accessToken: current.accessToken ?? '',
      expiresIn: Math.max(0, Math.floor((current.expiresAt - now()) / 1000)),
    }
  }

  function isFresh(current: Session): boolean {
    return current.accessToken !== null && current.expiresAt - now() > leadFor(current, refreshLeadMs)
  }

  function cancelTimer(): void {
    if (timer === null) return
    timers.clear(timer)
    timer = null
  }

  function startTimer(ms: number): void {
    cancelTimer()
    timer = timers.set(() => {
      timer = null
      void refresh().catch(() => undefined)
    }, ms)
  }

  function scheduleRefresh(current: Session): void {
    startTimer(Math.max(current.expiresAt - leadFor(current, refreshLeadMs) - now(), 1_000))
  }

  function scheduleRetry(): void {
    const delay = retryDelaysMs[Math.min(failures, retryDelaysMs.length - 1)] ?? 30_000
    failures += 1
    startTimer(delay)
  }

  async function clearStore(): Promise<void> {
    try {
      await options.store.clear()
    } catch {
      warn('Không xóa được session.bin')
    }
  }

  async function end(reason: SessionEndReason): Promise<void> {
    generation += 1
    cancelTimer()
    session = null
    failures = 0
    await clearStore()
    options.onSessionEnded(reason)
  }

  async function doRefresh(): Promise<AccessToken | null> {
    const current = session
    if (!current) return null
    const startedIn = generation
    cancelTimer()
    let tokens: DesktopTokens
    try {
      tokens = await options.client.refresh(current.refreshToken)
    } catch (error) {
      if (startedIn !== generation) return null
      if (isPermanent(error)) {
        // INVALID_REFRESH_TOKEN (401) và ACCOUNT_DISABLED (403) theo OpenAPI auth-service.
        await end(error.details.code === 'ACCOUNT_DISABLED' ? 'ACCOUNT_DISABLED' : 'REFRESH_FAILED')
        return null
      }
      scheduleRetry()
      throw error
    }
    // Đăng xuất hoặc đăng nhập lại trong lúc chờ: bỏ cặp token này.
    if (startedIn !== generation) return null
    failures = 0
    const next = sessionFrom(tokens, current.persisted)
    session = next
    if (next.persisted) {
      try {
        await options.store.save(tokens.refreshToken)
      } catch {
        warn('Không ghi được session.bin sau khi làm mới')
      }
    }
    scheduleRefresh(next)
    const token = tokenOf(next)
    options.onTokenRefreshed(token)
    return token
  }

  function refresh(): Promise<AccessToken | null> {
    refreshing ??= doRefresh().finally(() => {
      refreshing = null
    })
    return refreshing
  }

  /** Phiên mới sau đăng nhập hoặc đăng ký; phiên cũ (nếu có) được kết thúc ở auth-service. */
  async function begin(tokens: DesktopTokens, remember: boolean): Promise<LoginResult> {
    const previous = session
    generation += 1
    cancelTimer()
    failures = 0
    let persisted = false
    if (remember) {
      try {
        persisted = await options.store.save(tokens.refreshToken)
      } catch {
        warn('Không ghi được session.bin')
      }
    }
    // Không giữ đăng nhập (A2) hoặc không mã hóa được (E4): phiên chỉ nằm trong bộ nhớ.
    if (!persisted) await clearStore()
    const next = sessionFrom(tokens, persisted)
    session = next
    scheduleRefresh(next)
    if (previous) void options.client.logout(previous.refreshToken).catch(() => undefined)
    return { accessToken: tokens.accessToken, expiresIn: tokens.expiresIn, persisted }
  }

  return {
    async login({ email, password, remember }) {
      await ensureLoaded()
      return begin(await options.client.login(email, password), remember)
    },

    async register(params) {
      await ensureLoaded()
      // SCR-02 không có ô "Giữ đăng nhập": giữ như mặc định của SCR-01.
      return begin(await options.client.register(params), true)
    },

    async getAccessToken() {
      await ensureLoaded()
      const current = session
      if (!current) return null
      if (!refreshing && isFresh(current)) return tokenOf(current)
      try {
        return await refresh()
      } catch (error) {
        // Làm mới lỗi tạm thời nhưng token cũ còn dùng được vài giây: đưa token cũ, timer sẽ thử lại.
        if (session === current && current.accessToken && current.expiresAt - now() > 5_000) return tokenOf(current)
        throw error
      }
    },

    async logout() {
      await ensureLoaded()
      // Chờ lần làm mới đang chạy để gửi đúng refresh token mới nhất.
      if (refreshing) await refreshing.catch(() => null)
      const current = session
      generation += 1
      cancelTimer()
      session = null
      failures = 0
      await clearStore()
      // Renderer về SCR-01 ngay, không chờ auth-service.
      options.onSessionEnded('LOGGED_OUT')
      if (current) {
        try {
          await options.client.logout(current.refreshToken)
        } catch {
          // UC-AUTH-03 E1: phiên Keycloak tự hết theo thời hạn.
        }
      }
    },

    isSignedIn: () => session !== null,

    dispose: cancelTimer,
  }
}
