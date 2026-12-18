// Gọi nhóm endpoint đăng nhập cho desktop của auth-service qua Gateway (C08, OpenAPI auth-service).
// Main process chỉ gọi /auth/desktop/* và POST /auth/register (trả refresh token); REST nghiệp vụ do renderer gọi
// (mục "Phiên đăng nhập" của desktop.md).
// Không ghi token, mật khẩu ra log (P13).

import { z } from 'zod'
import { codeFromStatus } from '../../shared/errors'
import type { IpcError, RegisterParams } from '../../shared/ipc'

const desktopTokenResponseSchema = z.object({
  accessToken: z.string().min(1),
  expiresIn: z.number().int().positive(),
  refreshToken: z.string().min(1),
  refreshExpiresIn: z.number().int().nonnegative(),
  tokenType: z.literal('Bearer'),
})
export type DesktopTokens = z.infer<typeof desktopTokenResponseSchema>

const errorResponseSchema = z.looseObject({
  code: z.string().min(1),
  retryAfterSeconds: z.number().int().optional(),
  remainingAttempts: z.number().int().optional(),
  fieldErrors: z
    .array(z.object({ field: z.string(), code: z.string(), message: z.string().optional() }))
    .optional(),
})

/** Lỗi khi gọi auth-service. `status` 0 là không có response (mất mạng, hết thời gian chờ). */
export class AuthRequestError extends Error {
  constructor(readonly details: IpcError) {
    super(details.code)
    this.name = 'AuthRequestError'
  }
}

async function toRequestError(response: Response): Promise<AuthRequestError> {
  const body: unknown = await response.json().catch(() => null)
  const parsed = errorResponseSchema.safeParse(body)
  if (!parsed.success) return new AuthRequestError({ code: codeFromStatus(response.status), status: response.status })
  const { code, retryAfterSeconds, remainingAttempts, fieldErrors } = parsed.data
  return new AuthRequestError({ code, status: response.status, retryAfterSeconds, remainingAttempts, fieldErrors })
}

export interface AuthClientOptions {
  /** Gateway, ví dụ http://localhost:8080 (VITE_API_BASE_URL lúc build). */
  baseUrl: string
  /** `net.fetch` của Electron khi chạy thật; test truyền fetch giả. */
  fetch: (input: string, init: RequestInit) => Promise<Response>
  /** Phiên bản app cho header X-Client-Version (mục "Đóng gói và cập nhật" của desktop.md). */
  clientVersion: string
  timeoutMs?: number
}

export interface AuthClient {
  login(email: string, password: string): Promise<DesktopTokens>
  /** UC-AUTH-01 bước 7, 8: tạo tài khoản, auth-service đăng nhập thay và trả cặp token. */
  register(params: RegisterParams): Promise<DesktopTokens>
  refresh(refreshToken: string): Promise<DesktopTokens>
  logout(refreshToken: string): Promise<void>
}

export function createAuthClient(options: AuthClientOptions): AuthClient {
  const timeoutMs = options.timeoutMs ?? 10_000

  async function post(path: string, body: unknown, timeout = timeoutMs): Promise<Response> {
    const url = new URL(`/api/v1/auth/${path}`, options.baseUrl).href
    try {
      return await options.fetch(url, {
        method: 'POST',
        headers: {
          Accept: 'application/json',
          'Content-Type': 'application/json',
          'X-Client-Version': options.clientVersion,
        },
        body: JSON.stringify(body),
        credentials: 'omit',
        signal: AbortSignal.timeout(timeout),
      })
    } catch {
      throw new AuthRequestError({ code: 'NETWORK_ERROR', status: 0 })
    }
  }

  async function tokens(response: Response): Promise<DesktopTokens> {
    if (!response.ok) throw await toRequestError(response)
    const parsed = desktopTokenResponseSchema.safeParse(await response.json().catch(() => null))
    // Response sai hợp đồng thì coi như server lỗi; không ghi body vì có token.
    if (!parsed.success) throw new AuthRequestError({ code: 'INTERNAL_ERROR', status: response.status })
    return parsed.data
  }

  return {
    login: async (email, password) => tokens(await post('desktop/login', { email, password })),
    register: async (params) => tokens(await post('register', params)),
    refresh: async (refreshToken) => tokens(await post('desktop/refresh', { refreshToken })),
    logout: async (refreshToken) => {
      // Đăng xuất không chờ lâu: phiên trên máy đã xóa trước khi gọi.
      const response = await post('desktop/logout', { refreshToken }, Math.min(timeoutMs, 5_000))
      if (!response.ok) throw await toRequestError(response)
    },
  }
}
