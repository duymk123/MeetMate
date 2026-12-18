import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { SessionEndReason } from '../../shared/ipc'
import { AuthRequestError, type AuthClient, type DesktopTokens } from './auth-client'
import { createAuthManager } from './auth-manager'
import type { TokenStore } from './token-store'

// auth-service giả có xoay vòng refresh token (BR-AUTH-06): token đã dùng thì bị từ chối,
// nên hai lần làm mới song song với cùng token sẽ làm lần sau thất bại.
function fakeAuthService() {
  let issued = 0
  const valid = new Set<string>()
  const calls = { refresh: [] as string[], logout: [] as string[] }
  const refreshErrors: AuthRequestError[] = []
  let logoutFails = false

  const issue = (): DesktopTokens => {
    issued += 1
    const refreshToken = `refresh-${issued}`
    valid.add(refreshToken)
    return { accessToken: `access-${issued}`, expiresIn: 300, refreshToken, refreshExpiresIn: 1800, tokenType: 'Bearer' }
  }

  const client: AuthClient = {
    login: async () => issue(),
    register: async () => issue(),
    refresh: async (refreshToken) => {
      calls.refresh.push(refreshToken)
      await Promise.resolve()
      const error = refreshErrors.shift()
      if (error) throw error
      if (!valid.delete(refreshToken)) throw new AuthRequestError({ code: 'INVALID_REFRESH_TOKEN', status: 401 })
      return issue()
    },
    logout: async (refreshToken) => {
      calls.logout.push(refreshToken)
      if (logoutFails) throw new AuthRequestError({ code: 'NETWORK_ERROR', status: 0 })
      valid.delete(refreshToken)
    },
  }

  return {
    client,
    calls,
    /** Phiên đã lưu từ lần mở app trước. */
    seed: (refreshToken: string) => valid.add(refreshToken),
    /** `times` lần làm mới tới đều lỗi. */
    failNextRefresh: (code: string, status: number, times = 1) => {
      for (let i = 0; i < times; i += 1) refreshErrors.push(new AuthRequestError({ code, status }))
    },
    failLogout: () => {
      logoutFails = true
    },
  }
}

function memoryStore(canPersist = true): TokenStore & { value: string | null } {
  const store = {
    value: null as string | null,
    canPersist: async () => canPersist,
    load: async () => store.value,
    save: async (token: string) => {
      if (!canPersist) return false
      store.value = token
      return true
    },
    clear: async () => {
      store.value = null
    },
  }
  return store
}

function setup(options: { canPersist?: boolean; stored?: string } = {}) {
  const server = fakeAuthService()
  const store = memoryStore(options.canPersist ?? true)
  if (options.stored) {
    server.seed(options.stored)
    store.value = options.stored
  }
  const refreshed: string[] = []
  const ended: SessionEndReason[] = []
  const manager = createAuthManager({
    client: server.client,
    store,
    onTokenRefreshed: (token) => refreshed.push(token.accessToken),
    onSessionEnded: (reason) => ended.push(reason),
  })
  return { server, store, manager, refreshed, ended }
}

const login = { email: 'ha@example.com', password: 'matkhau123', remember: true }

beforeEach(() => {
  vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'Date'] })
})

afterEach(() => {
  vi.useRealTimers()
})

describe('đăng nhập', () => {
  it('giữ đăng nhập thì ghi refresh token đã mã hóa, renderer chỉ nhận access token', async () => {
    const { manager, store } = setup()
    const result = await manager.login(login)
    expect(result).toEqual({ accessToken: 'access-1', expiresIn: 300, persisted: true })
    expect(store.value).toBe('refresh-1')
    expect(JSON.stringify(result)).not.toContain('refresh')
  })

  it('không giữ đăng nhập (A2) thì phiên chỉ nằm trong bộ nhớ', async () => {
    const { manager, store } = setup()
    expect((await manager.login({ ...login, remember: false })).persisted).toBe(false)
    expect(store.value).toBeNull()
    expect(await manager.getAccessToken()).toEqual({ accessToken: 'access-1', expiresIn: 300 })
  })

  it('máy không mã hóa được (E4) thì vẫn đăng nhập, báo không lưu được', async () => {
    const { manager, store } = setup({ canPersist: false })
    expect((await manager.login(login)).persisted).toBe(false)
    expect(store.value).toBeNull()
  })
})

describe('đăng ký', () => {
  it('giữ phiên như đăng nhập có "Giữ đăng nhập" và tự làm mới (UC-AUTH-01 bước 9)', async () => {
    const { manager, store, server } = setup()
    const result = await manager.register({ verificationToken: 'v-1', fullName: 'Lê Thu Hà', password: 'matkhau123' })
    expect(result).toEqual({ accessToken: 'access-1', expiresIn: 300, persisted: true })
    expect(store.value).toBe('refresh-1')
    await vi.advanceTimersByTimeAsync(240_000)
    expect(server.calls.refresh).toEqual(['refresh-1'])
  })

  it('máy không mã hóa được thì phiên chỉ nằm trong bộ nhớ', async () => {
    const { manager, store } = setup({ canPersist: false })
    const result = await manager.register({ verificationToken: 'v-1', fullName: 'Lê Thu Hà', password: 'matkhau123' })
    expect(result.persisted).toBe(false)
    expect(store.value).toBeNull()
  })
})

describe('làm mới', () => {
  it('mở app có phiên đã lưu thì làm mới; ba lời gọi cùng lúc chỉ gửi một request (BR-AUTH-06)', async () => {
    const { manager, server, store, refreshed } = setup({ stored: 'refresh-0' })
    const tokens = await Promise.all([manager.getAccessToken(), manager.getAccessToken(), manager.getAccessToken()])
    expect(tokens.map((token) => token?.accessToken)).toEqual(['access-1', 'access-1', 'access-1'])
    expect(server.calls.refresh).toEqual(['refresh-0'])
    expect(store.value).toBe('refresh-1')
    expect(refreshed).toEqual(['access-1'])
  })

  it('tự làm mới trước khi hết hạn 60 giây và phát token mới', async () => {
    const { manager, server, store, refreshed } = setup()
    await manager.login(login)
    await vi.advanceTimersByTimeAsync(239_000)
    expect(server.calls.refresh).toEqual([])
    await vi.advanceTimersByTimeAsync(1_000)
    expect(server.calls.refresh).toEqual(['refresh-1'])
    expect(refreshed).toEqual(['access-2'])
    expect(store.value).toBe('refresh-2')
    expect(await manager.getAccessToken()).toEqual({ accessToken: 'access-2', expiresIn: 300 })
  })

  it('token còn hạn thì trả luôn, không gọi auth-service', async () => {
    const { manager, server } = setup()
    await manager.login(login)
    await vi.advanceTimersByTimeAsync(100_000)
    expect(await manager.getAccessToken()).toEqual({ accessToken: 'access-1', expiresIn: 200 })
    expect(server.calls.refresh).toEqual([])
  })

  it('refresh token bị từ chối thì xóa phiên trên máy, báo REFRESH_FAILED', async () => {
    const { manager, store, ended } = setup()
    store.value = 'refresh-cu'
    expect(await manager.getAccessToken()).toBeNull()
    expect(store.value).toBeNull()
    expect(ended).toEqual(['REFRESH_FAILED'])
  })

  it('tài khoản bị khóa lúc làm mới thì báo ACCOUNT_DISABLED', async () => {
    const { manager, server, store, ended } = setup({ stored: 'refresh-0' })
    server.failNextRefresh('ACCOUNT_DISABLED', 403)
    expect(await manager.getAccessToken()).toBeNull()
    expect(store.value).toBeNull()
    expect(ended).toEqual(['ACCOUNT_DISABLED'])
  })

  it('mất mạng thì giữ phiên đã lưu, tự thử lại sau 5 giây', async () => {
    const { manager, server, store, refreshed, ended } = setup({ stored: 'refresh-0' })
    server.failNextRefresh('NETWORK_ERROR', 0)
    await expect(manager.getAccessToken()).rejects.toMatchObject({ details: { code: 'NETWORK_ERROR' } })
    expect(store.value).toBe('refresh-0')
    expect(ended).toEqual([])
    await vi.advanceTimersByTimeAsync(5_000)
    expect(server.calls.refresh).toEqual(['refresh-0', 'refresh-0'])
    expect(refreshed).toEqual(['access-1'])
  })

  it('làm mới lỗi tạm thời nhưng token cũ còn hạn thì vẫn đưa token cũ', async () => {
    const { manager, server } = setup()
    await manager.login(login)
    await vi.advanceTimersByTimeAsync(239_000)
    // Lần theo hẹn giờ và lần renderer hỏi đều lỗi; access-1 còn 60 giây.
    server.failNextRefresh('IDENTITY_PROVIDER_UNAVAILABLE', 503, 2)
    await vi.advanceTimersByTimeAsync(1_000)
    expect(await manager.getAccessToken()).toEqual({ accessToken: 'access-1', expiresIn: 60 })
  })
})

describe('đăng xuất', () => {
  it('gửi refresh token lên auth-service, xóa phiên trên máy, báo LOGGED_OUT', async () => {
    const { manager, server, store, ended } = setup()
    expect(manager.isSignedIn()).toBe(false)
    await manager.login(login)
    expect(manager.isSignedIn()).toBe(true)
    await manager.logout()
    expect(manager.isSignedIn()).toBe(false)
    expect(server.calls.logout).toEqual(['refresh-1'])
    expect(store.value).toBeNull()
    expect(ended).toEqual(['LOGGED_OUT'])
    expect(await manager.getAccessToken()).toBeNull()
  })

  it('mất mạng vẫn xóa phiên trên máy (UC-AUTH-03 E1)', async () => {
    const { manager, server, store, ended } = setup()
    await manager.login(login)
    server.failLogout()
    await expect(manager.logout()).resolves.toBeUndefined()
    expect(store.value).toBeNull()
    expect(ended).toEqual(['LOGGED_OUT'])
  })

  it('đang làm mới thì chờ xong rồi gửi refresh token mới nhất', async () => {
    const { manager, server, store } = setup({ stored: 'refresh-0' })
    const pending = manager.getAccessToken()
    await manager.logout()
    await pending
    expect(server.calls.logout).toEqual(['refresh-1'])
    expect(store.value).toBeNull()
  })

  it('không còn hẹn giờ làm mới sau khi đăng xuất', async () => {
    const { manager, server } = setup()
    await manager.login(login)
    await manager.logout()
    await vi.advanceTimersByTimeAsync(600_000)
    expect(server.calls.refresh).toEqual([])
  })
})
