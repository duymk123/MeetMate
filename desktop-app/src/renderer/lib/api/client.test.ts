import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { clearAccessToken, setAccessToken } from '@/lib/auth/access-token'
import { session } from '@/lib/auth/session'
import { installFakeAuthBridge, removeFakeAuthBridge } from '@/test/fake-auth-bridge'
import type { SessionUser } from '@/types'
import { api, type ResponseInfo } from './client'

const user: SessionUser = {
  userId: 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa',
  email: 'ha@example.com',
  displayName: 'Hà',
  avatarUrl: null,
  roles: ['USER'],
}

type Call = { url: URL; init: RequestInit; authorization: string | null }

function stubFetch(...responses: (() => Response)[]): Call[] {
  const calls: Call[] = []
  vi.stubGlobal('fetch', async (url: URL, init: RequestInit) => {
    calls.push({ url, init, authorization: new Headers(init.headers).get('Authorization') })
    const next = responses[Math.min(calls.length, responses.length) - 1]
    if (!next) throw new Error('Thiếu response giả')
    return next()
  })
  return calls
}

beforeEach(() => {
  vi.stubEnv('VITE_API_BASE_URL', 'http://gateway.test')
  clearAccessToken()
  session.setAuthenticated(user)
})

afterEach(() => {
  vi.unstubAllGlobals()
  vi.unstubAllEnvs()
  removeFakeAuthBridge()
  session.setAnonymous()
})

describe('api', () => {
  it('gắn Bearer token, không gửi cookie, ghép base URL và query', async () => {
    setAccessToken({ accessToken: 'access-1', expiresIn: 300 })
    const calls = stubFetch(() => Response.json([{ teamId: 't' }]))
    const data = await api('/teams', { query: { page: 0, size: 20, q: undefined } })
    expect(data).toEqual([{ teamId: 't' }])
    expect(calls[0]?.url.href).toBe('http://gateway.test/api/v1/teams?page=0&size=20')
    expect(calls[0]?.authorization).toBe('Bearer access-1')
    expect(calls[0]?.init.credentials).toBe('omit')
  })

  it('object gửi JSON kèm Content-Type, chuỗi gửi nguyên', async () => {
    setAccessToken({ accessToken: 'access-1', expiresIn: 300 })
    const calls = stubFetch(() => Response.json({}))
    await api('/teams', { method: 'POST', body: { name: 'Nhóm' } })
    await api('/teams', { method: 'POST', body: '{"name":"Nhóm"}', headers: { 'Content-Type': 'application/json' } })
    expect(calls[0]?.init.body).toBe('{"name":"Nhóm"}')
    expect(new Headers(calls[0]?.init.headers).get('Content-Type')).toBe('application/json')
    expect(calls[1]?.init.body).toBe('{"name":"Nhóm"}')
  })

  it('token còn dưới 15 giây thì hỏi main trước khi gửi', async () => {
    const { bridge } = installFakeAuthBridge()
    bridge.accessToken.mockResolvedValue({ ok: true, value: { accessToken: 'access-2', expiresIn: 300 } })
    setAccessToken({ accessToken: 'access-1', expiresIn: 10 })
    const calls = stubFetch(() => Response.json({}))
    await api('/me')
    expect(bridge.accessToken).toHaveBeenCalledTimes(1)
    expect(calls[0]?.authorization).toBe('Bearer access-2')
  })

  it('gặp 401 thì lấy token một lần, gửi lại một lần', async () => {
    const { bridge } = installFakeAuthBridge()
    bridge.accessToken.mockResolvedValue({ ok: true, value: { accessToken: 'access-2', expiresIn: 300 } })
    setAccessToken({ accessToken: 'access-1', expiresIn: 300 })
    const calls = stubFetch(
      () => Response.json({ code: 'UNAUTHORIZED' }, { status: 401 }),
      () => Response.json({ ok: true }),
    )
    expect(await api('/me')).toEqual({ ok: true })
    expect(calls.map((call) => call.authorization)).toEqual(['Bearer access-1', 'Bearer access-2'])
    expect(session.get().status).toBe('authenticated')
  })

  it('vẫn 401 thì về SCR-01 và báo main xóa phiên', async () => {
    const { bridge } = installFakeAuthBridge()
    bridge.accessToken.mockResolvedValue({ ok: true, value: { accessToken: 'access-2', expiresIn: 300 } })
    setAccessToken({ accessToken: 'access-1', expiresIn: 300 })
    const calls = stubFetch(() => Response.json({ code: 'UNAUTHORIZED' }, { status: 401 }))
    await expect(api('/me')).rejects.toMatchObject({ code: 'UNAUTHORIZED', status: 401 })
    expect(calls).toHaveLength(2)
    expect(session.get().status).toBe('anonymous')
    expect(bridge.logout).toHaveBeenCalledTimes(1)
  })

  it('401 INVALID_CREDENTIALS (sai mật khẩu hiện tại) thì giữ phiên, không gửi lại', async () => {
    const { bridge } = installFakeAuthBridge()
    setAccessToken({ accessToken: 'access-1', expiresIn: 300 })
    const calls = stubFetch(() => Response.json({ code: 'INVALID_CREDENTIALS' }, { status: 401 }))
    await expect(api('/me/password', { method: 'POST', body: {} })).rejects.toMatchObject({
      code: 'INVALID_CREDENTIALS',
      status: 401,
    })
    expect(calls).toHaveLength(1)
    expect(bridge.accessToken).not.toHaveBeenCalled()
    expect(bridge.logout).not.toHaveBeenCalled()
    expect(session.get().status).toBe('authenticated')
  })

  it('main không còn phiên thì không gửi request, về SCR-01', async () => {
    installFakeAuthBridge()
    const calls = stubFetch(() => Response.json({}))
    await expect(api('/teams')).rejects.toMatchObject({ code: 'UNAUTHORIZED' })
    expect(calls).toHaveLength(0)
    expect(session.get().status).toBe('anonymous')
  })

  it('endpoint không cần đăng nhập không gắn token, không hỏi main', async () => {
    const { bridge } = installFakeAuthBridge()
    setAccessToken({ accessToken: 'access-1', expiresIn: 300 })
    const calls = stubFetch(() => new Response(null, { status: 202 }))
    await api('/auth/password/forgot', { method: 'POST', body: { email: 'ha@example.com' }, auth: false })
    expect(calls[0]?.authorization).toBeNull()
    expect(bridge.accessToken).not.toHaveBeenCalled()
  })

  it('lỗi theo code: câu của miền đè bảng chung, mã lạ dùng câu chung, kèm thời gian chờ', async () => {
    setAccessToken({ accessToken: 'access-1', expiresIn: 300 })
    stubFetch(() => Response.json({ code: 'CONCURRENT_UPDATE' }, { status: 409 }))
    await expect(api('/teams/1', { errorMessages: { CONCURRENT_UPDATE: 'Nhóm vừa thay đổi.' } })).rejects.toThrow(
      'Nhóm vừa thay đổi.',
    )
    stubFetch(() => Response.json({ code: 'MA_LA' }, { status: 409 }))
    await expect(api('/teams/1')).rejects.toMatchObject({ code: 'MA_LA', message: 'Đã có lỗi xảy ra. Vui lòng thử lại.' })
    stubFetch(() => Response.json({ code: 'ACCOUNT_TEMPORARILY_LOCKED', retryAfterSeconds: 900 }, { status: 423 }))
    await expect(api('/teams/1')).rejects.toMatchObject({ retryAfterSeconds: 900, message: expect.stringContaining('15 phút') })
  })

  it('không có body lỗi thì suy mã theo status; mất mạng thành NETWORK_ERROR', async () => {
    setAccessToken({ accessToken: 'access-1', expiresIn: 300 })
    stubFetch(() => new Response(null, { status: 503 }))
    await expect(api('/teams')).rejects.toMatchObject({ code: 'SERVICE_UNAVAILABLE', status: 503 })
    vi.stubGlobal('fetch', async () => {
      throw new TypeError('Failed to fetch')
    })
    await expect(api('/teams')).rejects.toMatchObject({ code: 'NETWORK_ERROR', status: 0 })
  })

  it('204 trả undefined', async () => {
    setAccessToken({ accessToken: 'access-1', expiresIn: 300 })
    stubFetch(() => new Response(null, { status: 204 }))
    expect(await api('/teams/1/invite-code', { method: 'DELETE' })).toBeUndefined()
  })

  it('onResponse nhận header và mốc giờ gửi, nhận của cả phản hồi lỗi', async () => {
    setAccessToken({ accessToken: 'access-1', expiresIn: 300 })
    stubFetch(
      () => Response.json({}, { headers: { Date: 'Sat, 19 Dec 2026 02:00:00 GMT' } }),
      () => new Response(null, { status: 503 }),
    )
    const infos: { date: string | null; sentAt: number; receivedAt: number }[] = []
    const onResponse = ({ headers, sentAt, receivedAt }: ResponseInfo) =>
      infos.push({ date: headers.get('Date'), sentAt, receivedAt })
    const before = Date.now()
    await api('/meetings/1/join', { method: 'POST', onResponse })
    await expect(api('/teams', { onResponse })).rejects.toMatchObject({ code: 'SERVICE_UNAVAILABLE' })
    expect(infos).toHaveLength(2)
    expect(infos[0]?.date).toBe('Sat, 19 Dec 2026 02:00:00 GMT')
    expect(infos[0]?.sentAt).toBeGreaterThanOrEqual(before)
    expect(infos[0]?.receivedAt).toBeGreaterThanOrEqual(infos[0]?.sentAt ?? Infinity)
  })
})
