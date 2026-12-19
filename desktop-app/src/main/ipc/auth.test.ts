import { describe, expect, it, vi } from 'vitest'
import { IPC } from '../../shared/ipc'
import { AuthRequestError } from '../auth/auth-client'
import type { AuthManager } from '../auth/auth-manager'
import { registerAuthIpc } from './auth'

type FakeEvent = { trusted: boolean }
type Handler = (event: FakeEvent, ...args: unknown[]) => unknown

function setup(overrides: Partial<AuthManager> = {}) {
  const handlers = new Map<string, Handler>()
  const manager: AuthManager = {
    login: vi.fn(async () => ({ accessToken: 'access-1', expiresIn: 300, persisted: true })),
    register: vi.fn(async () => ({ accessToken: 'access-1', expiresIn: 300, persisted: true })),
    getAccessToken: vi.fn(async () => ({ accessToken: 'access-1', expiresIn: 120 })),
    logout: vi.fn(async () => undefined),
    isSignedIn: vi.fn(() => true),
    dispose: vi.fn(),
    ...overrides,
  }
  registerAuthIpc<FakeEvent>({ handle: (channel, listener) => handlers.set(channel, listener) }, manager, (event) => event.trusted)
  const invoke = (channel: string, trusted: boolean, ...args: unknown[]) => {
    const handler = handlers.get(channel)
    if (!handler) throw new Error(`Chưa đăng ký ${channel}`)
    return Promise.resolve(handler({ trusted }, ...args))
  }
  return { manager, invoke, handlers }
}

const params = { email: 'ha@example.com', password: 'matkhau123', remember: true }
const registration = { verificationToken: 'v-1', fullName: 'Lê Thu Hà', displayName: 'Hà', password: 'matkhau123' }

describe('registerAuthIpc', () => {
  it('đăng ký đủ bốn kênh invoke của bảng IPC', () => {
    expect([...setup().handlers.keys()]).toEqual([IPC.authLogin, IPC.authRegister, IPC.authAccessToken, IPC.authLogout])
  })

  it('từ chối lời gọi từ trang không phải giao diện của app', async () => {
    const { manager, invoke } = setup()
    await expect(invoke(IPC.authLogin, false, params)).rejects.toThrow()
    await expect(invoke(IPC.authRegister, false, registration)).rejects.toThrow()
    await expect(invoke(IPC.authAccessToken, false)).rejects.toThrow()
    await expect(invoke(IPC.authLogout, false)).rejects.toThrow()
    expect(manager.login).not.toHaveBeenCalled()
    expect(manager.register).not.toHaveBeenCalled()
    expect(manager.logout).not.toHaveBeenCalled()
  })

  it('auth:register kiểm tham số rồi trả access token; lỗi của auth-service đi trong kết quả', async () => {
    const { manager, invoke } = setup()
    const invalid = await invoke(IPC.authRegister, true, { ...registration, fullName: ' A ', password: 'mat-khau-bi-mat' })
    expect(invalid).toMatchObject({ ok: false, error: { code: 'VALIDATION_ERROR', fieldErrors: [{ field: 'fullName' }] } })
    expect(JSON.stringify(invalid)).not.toContain('mat-khau-bi-mat')
    expect(manager.register).not.toHaveBeenCalled()

    expect(await invoke(IPC.authRegister, true, registration)).toEqual({
      ok: true,
      value: { accessToken: 'access-1', expiresIn: 300, persisted: true },
    })
    const weak = setup({
      register: async () => {
        throw new AuthRequestError({ code: 'WEAK_PASSWORD', status: 400 })
      },
    })
    expect(await weak.invoke(IPC.authRegister, true, registration)).toEqual({
      ok: false,
      error: { code: 'WEAK_PASSWORD', status: 400 },
    })
  })

  it('tham số sai thì trả VALIDATION_ERROR, không gọi auth-service, không đưa lại mật khẩu', async () => {
    const { manager, invoke } = setup()
    const result = await invoke(IPC.authLogin, true, { ...params, email: 'sai', password: 'mat-khau-bi-mat' })
    expect(result).toMatchObject({ ok: false, error: { code: 'VALIDATION_ERROR', status: 400 } })
    expect(JSON.stringify(result)).not.toContain('mat-khau-bi-mat')
    expect(manager.login).not.toHaveBeenCalled()
  })

  it('đăng nhập thành công trả access token, không có refresh token', async () => {
    const { invoke } = setup()
    expect(await invoke(IPC.authLogin, true, params)).toEqual({
      ok: true,
      value: { accessToken: 'access-1', expiresIn: 300, persisted: true },
    })
  })

  it('lỗi của auth-service đi trong kết quả để renderer đọc được code', async () => {
    const { invoke } = setup({
      login: async () => {
        throw new AuthRequestError({ code: 'ACCOUNT_TEMPORARILY_LOCKED', status: 423, retryAfterSeconds: 900 })
      },
    })
    expect(await invoke(IPC.authLogin, true, params)).toEqual({
      ok: false,
      error: { code: 'ACCOUNT_TEMPORARILY_LOCKED', status: 423, retryAfterSeconds: 900 },
    })
  })

  it('auth:access-token trả token, null khi không có phiên, lỗi mạng trong kết quả', async () => {
    expect(await setup().invoke(IPC.authAccessToken, true)).toEqual({
      ok: true,
      value: { accessToken: 'access-1', expiresIn: 120 },
    })
    expect(await setup({ getAccessToken: async () => null }).invoke(IPC.authAccessToken, true)).toEqual({
      ok: true,
      value: null,
    })
    const offline = setup({
      getAccessToken: async () => {
        throw new AuthRequestError({ code: 'NETWORK_ERROR', status: 0 })
      },
    })
    expect(await offline.invoke(IPC.authAccessToken, true)).toEqual({
      ok: false,
      error: { code: 'NETWORK_ERROR', status: 0 },
    })
  })
})
