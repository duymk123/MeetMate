import { describe, expect, it, vi } from 'vitest'
import { AuthRequestError, createAuthClient } from './auth-client'

const tokens = {
  accessToken: 'access-1',
  expiresIn: 300,
  refreshToken: 'refresh-1',
  refreshExpiresIn: 1800,
  tokenType: 'Bearer',
}

function clientWith(fetch: (url: string, init: RequestInit) => Promise<Response>) {
  return createAuthClient({ baseUrl: 'http://gateway.test', fetch, clientVersion: '0.1.0' })
}

async function errorOf(promise: Promise<unknown>): Promise<AuthRequestError> {
  const error = await promise.catch((caught: unknown) => caught)
  if (!(error instanceof AuthRequestError)) throw new Error('Không ném AuthRequestError')
  return error
}

describe('createAuthClient', () => {
  it('gọi /api/v1/auth/desktop/login qua Gateway, không gửi cookie, kèm phiên bản app', async () => {
    const fetch = vi.fn(async () => Response.json(tokens))
    const result = await clientWith(fetch).login('ha@example.com', 'matkhau123')
    expect(result).toEqual(tokens)
    const [url, init] = fetch.mock.calls[0] as unknown as [string, RequestInit]
    expect(url).toBe('http://gateway.test/api/v1/auth/desktop/login')
    expect(init.method).toBe('POST')
    expect(init.credentials).toBe('omit')
    expect(new Headers(init.headers).get('X-Client-Version')).toBe('0.1.0')
    expect(JSON.parse(init.body as string)).toEqual({ email: 'ha@example.com', password: 'matkhau123' })
  })

  it('đăng ký gọi /api/v1/auth/register và nhận cặp token như đăng nhập (UC-AUTH-01 bước 8)', async () => {
    const fetch = vi.fn(async () => Response.json(tokens, { status: 201 }))
    const params = { verificationToken: 'v-1', fullName: 'Lê Thu Hà', password: 'matkhau123' }
    expect(await clientWith(fetch).register(params)).toEqual(tokens)
    const [url, init] = fetch.mock.calls[0] as unknown as [string, RequestInit]
    expect(url).toBe('http://gateway.test/api/v1/auth/register')
    expect(JSON.parse(init.body as string)).toEqual(params)
  })

  it('đăng ký lỗi mang code của auth-service', async () => {
    const fetch = async () => Response.json({ code: 'VERIFICATION_EXPIRED', message: 'x' }, { status: 400 })
    const error = await errorOf(clientWith(fetch).register({ verificationToken: 'v', fullName: 'Hà', password: 'x' }))
    expect(error.details).toEqual({ code: 'VERIFICATION_EXPIRED', status: 400 })
  })

  it('đọc code và trường phụ của ErrorResponse', async () => {
    const fetch = async () =>
      Response.json(
        { code: 'ACCOUNT_TEMPORARILY_LOCKED', message: 'x', timestamp: 't', path: 'p', retryAfterSeconds: 900 },
        { status: 423 },
      )
    const error = await errorOf(clientWith(fetch).login('ha@example.com', 'sai'))
    expect(error.details).toEqual({ code: 'ACCOUNT_TEMPORARILY_LOCKED', status: 423, retryAfterSeconds: 900 })
  })

  it('body không có code thì suy theo status', async () => {
    const error = await errorOf(clientWith(async () => new Response(null, { status: 503 })).refresh('r'))
    expect(error.details).toEqual({ code: 'SERVICE_UNAVAILABLE', status: 503 })
  })

  it('mất mạng thành NETWORK_ERROR với status 0', async () => {
    const fetch = async (): Promise<Response> => {
      throw new TypeError('fetch failed')
    }
    expect((await errorOf(clientWith(fetch).refresh('r'))).details).toEqual({ code: 'NETWORK_ERROR', status: 0 })
  })

  it('response sai hợp đồng không được dùng làm token', async () => {
    const fetch = async () => Response.json({ accessToken: 'a' })
    expect((await errorOf(clientWith(fetch).refresh('r'))).details.code).toBe('INTERNAL_ERROR')
  })

  it('đăng xuất gửi refresh token, nhận 204', async () => {
    const fetch = vi.fn(async () => new Response(null, { status: 204 }))
    await clientWith(fetch).logout('refresh-1')
    const [url, init] = fetch.mock.calls[0] as unknown as [string, RequestInit]
    expect(url).toBe('http://gateway.test/api/v1/auth/desktop/logout')
    expect(JSON.parse(init.body as string)).toEqual({ refreshToken: 'refresh-1' })
  })
})
