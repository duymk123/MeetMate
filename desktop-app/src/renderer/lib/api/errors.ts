import { codeFromStatus } from '@shared/errors'

// Lỗi hiển thị theo `code` của ErrorResponse (mục 17.4 COMMON-ARCHITECTURE, mã lỗi dùng chung ở
// docs/use-cases/README.md, mã lỗi auth ở UC-AUTH-02). Mã lỗi riêng của một miền khai ở lib/api/<miền>.ts
// và truyền qua `errorMessages` của api client.

export interface ErrorDetails {
  code: string
  /** HTTP status; 0 khi không có response. */
  status: number
  retryAfterSeconds?: number
  remainingAttempts?: number
  fieldErrors?: { field: string; code: string; message?: string }[]
}

export type ErrorMessage = string | ((error: ErrorDetails) => string)
export type ErrorMessages = Readonly<Record<string, ErrorMessage>>

/** "45 giây", "15 phút". */
export function formatWait(seconds: number): string {
  return seconds < 60 ? `${seconds} giây` : `${Math.ceil(seconds / 60)} phút`
}

const FALLBACK_MESSAGE = 'Đã có lỗi xảy ra. Vui lòng thử lại.'

export const errorMessages: ErrorMessages = {
  VALIDATION_ERROR: 'Vui lòng kiểm tra lại thông tin đã nhập.',
  UNAUTHORIZED: 'Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.',
  FORBIDDEN: 'Bạn không có quyền thực hiện thao tác này.',
  NOT_FOUND: 'Không tìm thấy dữ liệu được yêu cầu.',
  CONCURRENT_UPDATE: 'Dữ liệu vừa được thay đổi. Vui lòng tải lại rồi thử lại.',
  INVALID_STATE: 'Thao tác không còn hợp lệ với trạng thái hiện tại.',
  RATE_LIMITED: (error) =>
    error.retryAfterSeconds !== undefined
      ? `Bạn thao tác quá nhiều lần. Thử lại sau ${formatWait(error.retryAfterSeconds)}.`
      : 'Bạn thao tác quá nhiều lần. Vui lòng thử lại sau.',
  NETWORK_ERROR: 'Không kết nối được máy chủ. Hãy kiểm tra mạng và thử lại.',
  SERVICE_UNAVAILABLE: 'Hệ thống đang bận. Vui lòng thử lại sau ít phút.',
  GATEWAY_TIMEOUT: 'Máy chủ phản hồi quá lâu. Vui lòng thử lại.',
  INTERNAL_ERROR: FALLBACK_MESSAGE,
  // UC-AUTH-02. E1 không nói rõ sai email hay mật khẩu.
  INVALID_CREDENTIALS: 'Email hoặc mật khẩu không đúng.',
  ACCOUNT_TEMPORARILY_LOCKED: (error) =>
    error.retryAfterSeconds !== undefined
      ? `Tài khoản tạm bị khóa do đăng nhập sai nhiều lần. Thử lại sau ${formatWait(error.retryAfterSeconds)}.`
      : 'Tài khoản tạm bị khóa do đăng nhập sai nhiều lần. Vui lòng thử lại sau.',
  ACCOUNT_DISABLED: 'Tài khoản đã bị khóa. Vui lòng liên hệ quản trị viên.',
  IDENTITY_PROVIDER_UNAVAILABLE: 'Dịch vụ đăng nhập đang gián đoạn. Vui lòng thử lại sau ít phút.',
  INVALID_REFRESH_TOKEN: 'Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.',
}

function messageFor(details: ErrorDetails, overrides?: ErrorMessages): string {
  const message = overrides?.[details.code] ?? errorMessages[details.code]
  if (message === undefined) return FALLBACK_MESSAGE
  return typeof message === 'function' ? message(details) : message
}

/** Lỗi của mọi lời gọi REST và IPC. Mã lạ dùng câu chung, không làm hỏng màn hình. */
export class ApiError extends Error implements ErrorDetails {
  readonly code: string
  readonly status: number
  readonly retryAfterSeconds?: number
  readonly remainingAttempts?: number
  readonly fieldErrors?: ErrorDetails['fieldErrors']

  constructor(details: ErrorDetails, overrides?: ErrorMessages) {
    super(messageFor(details, overrides))
    this.name = 'ApiError'
    this.code = details.code
    this.status = details.status
    this.retryAfterSeconds = details.retryAfterSeconds
    this.remainingAttempts = details.remainingAttempts
    this.fieldErrors = details.fieldErrors
  }
}

function numberOrUndefined(value: unknown): number | undefined {
  return typeof value === 'number' && Number.isFinite(value) ? value : undefined
}

/** Đọc ErrorResponse từ response lỗi; body không có `code` thì suy theo HTTP status. */
export async function toApiError(response: Response, overrides?: ErrorMessages): Promise<ApiError> {
  const body: unknown = await response.json().catch(() => null)
  const problem = typeof body === 'object' && body !== null ? (body as Record<string, unknown>) : {}
  const code = typeof problem.code === 'string' && problem.code ? problem.code : codeFromStatus(response.status)
  const fieldErrors = Array.isArray(problem.fieldErrors) ? (problem.fieldErrors as ErrorDetails['fieldErrors']) : undefined
  return new ApiError(
    {
      code,
      status: response.status,
      retryAfterSeconds: numberOrUndefined(problem.retryAfterSeconds),
      remainingAttempts: numberOrUndefined(problem.remainingAttempts),
      fieldErrors,
    },
    overrides,
  )
}
