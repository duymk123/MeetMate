import { waitFor } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { installFakeAuthBridge, removeFakeAuthBridge } from '@/test/fake-auth-bridge'

// Mỗi test nạp lại module để trạng thái phiên, token trong bộ nhớ và việc nghe sự kiện bắt đầu từ đầu.
async function load() {
  vi.resetModules()
  const actions = await import('./session-actions')
  const { session } = await import('./session')
  return { ...actions, session }
}

const profile = {
  userId: 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa',
  email: 'ha@example.com',
  fullName: 'Nguyễn Thu Hà',
  displayName: 'Hà',
  avatarUrl: null,
  roles: ['USER', 'ADMIN', 'VAI_TRO_LA'],
  createdAt: '2026-12-01T00:00:00Z',
  version: 0,
}

function stubMe(response: () => Response = () => Response.json(profile)): string[] {
  const authorizations: string[] = []
  vi.stubGlobal('fetch', async (url: URL, init: RequestInit) => {
    if (url.pathname !== '/api/v1/me') throw new Error('Đường dẫn ngoài hợp đồng ' + url.pathname)
    authorizations.push(new Headers(init.headers).get('Authorization') ?? '')
    return response()
  })
  return authorizations
}

beforeEach(() => {
  vi.stubEnv('VITE_API_BASE_URL', 'http://gateway.test')
})

afterEach(() => {
  vi.unstubAllGlobals()
  vi.unstubAllEnvs()
  removeFakeAuthBridge()
})

describe('mở app (UC-AUTH-02 A1)', () => {
  it('không có phiên đã lưu thì về SCR-01', async () => {
    installFakeAuthBridge()
    const authorizations = stubMe()
    const { bootstrapSession, session } = await load()
    expect(session.get().status).toBe('loading')
    await bootstrapSession()
    expect(session.get().status).toBe('anonymous')
    expect(authorizations).toEqual([])
  })

  it('có phiên thì gọi /me bằng token từ main, vai trò lạ bị bỏ qua', async () => {
    const { bridge } = installFakeAuthBridge()
    bridge.accessToken.mockResolvedValue({ ok: true, value: { accessToken: 'access-1', expiresIn: 300 } })
    const authorizations = stubMe()
    const { bootstrapSession, session } = await load()
    await bootstrapSession()
    expect(session.get()).toEqual({
      status: 'authenticated',
      user: { userId: profile.userId, email: profile.email, displayName: 'Hà', avatarUrl: null, roles: ['USER', 'ADMIN'] },
    })
    expect(authorizations).toEqual(['Bearer access-1'])
  })

  it('mất mạng thì báo lỗi kèm thử lại, main làm mới được thì tự vào app', async () => {
    const { bridge, emitTokenRefreshed } = installFakeAuthBridge()
    bridge.accessToken.mockResolvedValue({ ok: false, error: { code: 'NETWORK_ERROR', status: 0 } })
    stubMe()
    const { bootstrapSession, session } = await load()
    await bootstrapSession()
    expect(session.get()).toMatchObject({ status: 'loading', error: expect.stringContaining('Không kết nối được') })
    bridge.accessToken.mockResolvedValue({ ok: true, value: { accessToken: 'access-2', expiresIn: 300 } })
    emitTokenRefreshed({ accessToken: 'access-2', expiresIn: 300 })
    await waitFor(() => expect(session.get().status).toBe('authenticated'))
  })

  it('main báo phiên kết thúc thì về SCR-01', async () => {
    const { bridge, emitSessionEnded } = installFakeAuthBridge()
    bridge.accessToken.mockResolvedValue({ ok: true, value: { accessToken: 'access-1', expiresIn: 300 } })
    stubMe()
    const { bootstrapSession, session } = await load()
    await bootstrapSession()
    emitSessionEnded({ reason: 'ACCOUNT_DISABLED' })
    expect(session.get().status).toBe('anonymous')
  })
})

describe('đăng nhập (UC-AUTH-02)', () => {
  const params = { email: 'ha@example.com', password: 'matkhau123', remember: true }

  it('thành công thì gửi tham số qua main, gọi /me, vào app', async () => {
    const { bridge } = installFakeAuthBridge()
    const authorizations = stubMe()
    const { login, session } = await load()
    expect(await login(params)).toEqual({ warning: null })
    expect(bridge.login).toHaveBeenCalledWith(params)
    expect(authorizations).toEqual(['Bearer access-1'])
    expect(session.get().status).toBe('authenticated')
  })

  it('giữ đăng nhập mà máy không lưu được thì trả câu báo E4', async () => {
    const { bridge } = installFakeAuthBridge()
    bridge.login.mockResolvedValue({ ok: true, value: { accessToken: 'access-1', expiresIn: 300, persisted: false } })
    stubMe()
    const { login, SESSION_NOT_SAVED_MESSAGE } = await load()
    expect(await login(params)).toEqual({ warning: SESSION_NOT_SAVED_MESSAGE })
    expect(await login({ ...params, remember: false })).toEqual({ warning: null })
  })

  it('sai email hoặc mật khẩu thì ném lỗi không nói rõ trường nào (E1)', async () => {
    const { bridge } = installFakeAuthBridge()
    bridge.login.mockResolvedValue({ ok: false, error: { code: 'INVALID_CREDENTIALS', status: 401 } })
    const authorizations = stubMe()
    const { login, session } = await load()
    session.setAnonymous()
    await expect(login(params)).rejects.toMatchObject({
      code: 'INVALID_CREDENTIALS',
      message: 'Email hoặc mật khẩu không đúng.',
    })
    expect(authorizations).toEqual([])
    expect(session.get().status).toBe('anonymous')
  })

  it('bị khóa tạm thì lỗi mang thời gian chờ (E2)', async () => {
    const { bridge } = installFakeAuthBridge()
    bridge.login.mockResolvedValue({
      ok: false,
      error: { code: 'ACCOUNT_TEMPORARILY_LOCKED', status: 423, retryAfterSeconds: 300 },
    })
    const { login } = await load()
    await expect(login(params)).rejects.toMatchObject({ retryAfterSeconds: 300, message: expect.stringContaining('5 phút') })
  })

  it('không lấy được hồ sơ thì xóa phiên vừa tạo, chưa vào app', async () => {
    const { bridge } = installFakeAuthBridge()
    stubMe(() => new Response(null, { status: 503 }))
    const { login, session } = await load()
    await expect(login(params)).rejects.toMatchObject({ code: 'SERVICE_UNAVAILABLE' })
    expect(bridge.logout).toHaveBeenCalledTimes(1)
    expect(session.get().status).toBe('anonymous')
  })
})

describe('đăng xuất (UC-AUTH-03)', () => {
  it('báo main xóa phiên rồi về SCR-01', async () => {
    const { bridge } = installFakeAuthBridge()
    stubMe()
    const { login, logout, session } = await load()
    await login({ email: 'ha@example.com', password: 'matkhau123', remember: true })
    await logout()
    expect(bridge.logout).toHaveBeenCalledTimes(1)
    expect(session.get().status).toBe('anonymous')
  })
})
