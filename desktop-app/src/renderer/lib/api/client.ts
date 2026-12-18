import { clearAccessToken, getAccessToken, renewAccessToken } from '@/lib/auth/access-token'
import { authBridge } from '@/lib/auth/bridge'
import { isDevUser } from '@/lib/auth/dev-users'
import { session } from '@/lib/auth/session'
import { ApiError, toApiError, type ErrorMessages } from './errors'

// API client duy nhất của renderer (DA-3), theo mục 17.2 COMMON-ARCHITECTURE với ba điểm khác của desktop
// (mục "Gọi REST" của desktop.md): base URL từ VITE_API_BASE_URL, token lấy qua IPC, `credentials: 'omit'`.
// Header X-Client-Version chưa gửi từ renderer vì CORS của Gateway chưa cho phép (chờ NEN-GW-04).

const PREFIX = '/api/v1'

/** Header và mốc giờ máy (epoch ms) của một phản hồi, cho việc cần đọc header như ước lệch giờ (audio/clock.ts). */
export interface ResponseInfo {
  headers: Headers
  sentAt: number
  receivedAt: number
}

export interface RequestOptions {
  /** Mặc định GET. */
  method?: string
  /** Object thì gửi JSON; chuỗi, FormData, Blob gửi nguyên. */
  body?: unknown
  query?: Record<string, string | number | boolean | null | undefined>
  headers?: HeadersInit
  /** false cho endpoint `security: []` (đăng ký, OTP, quên mật khẩu): không gắn token. */
  auth?: boolean
  signal?: AbortSignal
  /** Câu báo lỗi cho mã lỗi riêng của miền, đè lên bảng chung trong errors.ts. */
  errorMessages?: ErrorMessages
  /** Gọi với mỗi phản hồi nhận được, kể cả lượt gửi lại sau 401. Chỉ thấy header CORS của Gateway cho lộ ra. */
  onResponse?: (info: ResponseInfo) => void
}

function buildUrl(path: string, query: RequestOptions['query']): URL {
  const url = new URL(PREFIX + path, import.meta.env.VITE_API_BASE_URL)
  for (const [key, value] of Object.entries(query ?? {})) {
    if (value !== undefined && value !== null) url.searchParams.set(key, String(value))
  }
  return url
}

function encodeBody(body: unknown, headers: Headers): BodyInit | undefined {
  if (body === undefined || body === null) return undefined
  if (typeof body === 'string' || body instanceof FormData || body instanceof Blob || body instanceof URLSearchParams) {
    return body
  }
  if (!headers.has('Content-Type')) headers.set('Content-Type', 'application/json')
  return JSON.stringify(body)
}

/** Tài khoản giả ở bản dev gọi mock không cần token (lib/auth/dev-users.ts). */
function isDevSession(): boolean {
  const user = session.get().user
  return import.meta.env.DEV && user !== null && isDevUser(user)
}

/**
 * 401 mang INVALID_CREDENTIALS là sai mật khẩu người dùng vừa nhập (UC-AUTH-05 E3), không phải token hỏng: không lấy
 * token mới, không kết thúc phiên.
 */
async function isWrongPassword(response: Response): Promise<boolean> {
  const body: unknown = await response.clone().json().catch(() => null)
  return typeof body === 'object' && body !== null && (body as { code?: unknown }).code === 'INVALID_CREDENTIALS'
}

/** Phiên không còn dùng được: về SCR-01 và báo main xóa phiên (desktop.md, "Renderer gặp 401"). */
function endSession(): void {
  clearAccessToken()
  session.setAnonymous()
  void authBridge()?.logout()
}

async function send(url: URL, init: RequestInit, token: string | null, options: RequestOptions): Promise<Response> {
  const headers = new Headers(init.headers)
  if (token) headers.set('Authorization', `Bearer ${token}`)
  const sentAt = Date.now()
  let response: Response
  try {
    response = await fetch(url, { ...init, headers })
  } catch (error) {
    // Hủy do TanStack Query hay người dùng: giữ nguyên lỗi hủy.
    if (options.signal?.aborted) throw error
    throw new ApiError({ code: 'NETWORK_ERROR', status: 0 }, options.errorMessages)
  }
  options.onResponse?.({ headers: response.headers, sentAt, receivedAt: Date.now() })
  return response
}

/** Trả JSON hoặc undefined (204, body rỗng). Lỗi luôn là ApiError mang `code`. */
export async function api<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const auth = options.auth !== false
  const headers = new Headers(options.headers)
  if (!headers.has('Accept')) headers.set('Accept', 'application/json')
  const init: RequestInit = {
    method: options.method ?? 'GET',
    headers,
    body: encodeBody(options.body, headers),
    credentials: 'omit',
    signal: options.signal,
  }
  const url = buildUrl(path, options.query)

  let token: string | null = null
  if (auth) {
    token = await getAccessToken()
    if (!token && !isDevSession()) {
      endSession()
      throw new ApiError({ code: 'UNAUTHORIZED', status: 401 }, options.errorMessages)
    }
  }

  let response = await send(url, init, token, options)
  if (response.status === 401 && auth && !(await isWrongPassword(response))) {
    // Lấy token một lần, gửi lại một lần. Vẫn 401 thì về SCR-01.
    const renewed = await renewAccessToken().catch(() => null)
    if (renewed) response = await send(url, init, renewed, options)
    if (response.status === 401) {
      const error = await toApiError(response, options.errorMessages)
      endSession()
      throw error
    }
  }

  if (!response.ok) throw await toApiError(response, options.errorMessages)
  if (response.status === 204) return undefined as T
  const text = await response.text()
  return (text ? JSON.parse(text) : undefined) as T
}
