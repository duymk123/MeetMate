// Hợp đồng IPC dùng chung cho main, preload, renderer (mục "IPC" của desktop.md).
// Mọi kênh có dạng <miền>:<việc>. Tham số kiểm bằng Zod ở main trước khi xử lý (DA-2); schema ở ipc-schemas.ts
// để preload chỉ gói tên kênh, không gói Zod.
// Muốn thêm kênh khác bảng IPC trong desktop.md thì sửa desktop.md trước, trong cùng PR.

import type { LoginParams, LoopbackAllowParams, NotifyParams, RegisterParams, TrayUnreadParams } from './ipc-schemas'

export type { LoginParams, LoopbackAllowParams, NotifyParams, RegisterParams, TrayUnreadParams }

export const IPC = {
  authLogin: 'auth:login',
  authRegister: 'auth:register',
  authAccessToken: 'auth:access-token',
  authLogout: 'auth:logout',
  authTokenRefreshed: 'auth:token-refreshed',
  authSessionEnded: 'auth:session-ended',
  notifyShow: 'notify:show',
  trayUnread: 'tray:unread',
  linkOpen: 'link:open',
  captureLoopbackAllow: 'capture:loopback-allow',
} as const

/**
 * Kết quả của kênh invoke. Electron làm mất các trường riêng của Error khi ném qua IPC,
 * nên lỗi đi trong giá trị trả về, kèm `code` theo ErrorResponse của OpenAPI.
 */
export type IpcResult<T> = { ok: true; value: T } | { ok: false; error: IpcError }

export interface IpcError {
  /** Mã lỗi theo OpenAPI, hoặc NETWORK_ERROR khi không gọi được server. */
  code: string
  /** HTTP status; 0 khi không có response. */
  status: number
  retryAfterSeconds?: number
  remainingAttempts?: number
  fieldErrors?: { field: string; code: string; message?: string }[]
}

/** Access token cho renderer; `expiresIn` tính bằng giây như DesktopTokenResponse. */
export interface AccessToken {
  accessToken: string
  expiresIn: number
}

/** `persisted` sai khi không giữ đăng nhập hoặc máy không mã hóa được (UC-AUTH-02 A2, E4). */
export interface LoginResult extends AccessToken {
  persisted: boolean
}

export const SESSION_END_REASONS = ['REFRESH_FAILED', 'ACCOUNT_DISABLED', 'LOGGED_OUT'] as const
export type SessionEndReason = (typeof SESSION_END_REASONS)[number]

export interface SessionEnded {
  reason: SessionEndReason
}

/** Nhóm `auth` của `window.meetmate`. */
export interface MeetmateAuthApi {
  login(params: LoginParams): Promise<IpcResult<LoginResult>>
  /** Tạo tài khoản rồi giữ phiên như đăng nhập có "Giữ đăng nhập" (UC-AUTH-01 bước 8, 9). */
  register(params: RegisterParams): Promise<IpcResult<LoginResult>>
  /** Access token còn hạn; main tự làm mới khi cần. `null` khi không có phiên. */
  accessToken(): Promise<IpcResult<AccessToken | null>>
  /** Không lỗi: mất mạng vẫn xóa phiên trên máy (UC-AUTH-03 E1). */
  logout(): Promise<void>
  /** Trả hàm hủy đăng ký. */
  onTokenRefreshed(listener: (token: AccessToken) => void): () => void
  onSessionEnded(listener: (event: SessionEnded) => void): () => void
}

/**
 * `link:open`: đường dẫn trong app đã qua parseDeepLink (deep-link.ts). `notificationId` có khi người dùng bấm
 * thông báo Windows, để renderer đánh dấu đã đọc (UC-NOTI-01 bước 5).
 */
export interface LinkOpen {
  path: string
  notificationId?: string
}

/** Nhóm `notify`: thông báo Windows (UC-NOTI-01 bước 4). Tham số sai thì main bỏ qua. */
export interface MeetmateNotifyApi {
  show(params: NotifyParams): Promise<void>
}

/** Nhóm `tray`: số chưa đọc ở khay hệ thống và nút trên taskbar. */
export interface MeetmateTrayApi {
  setUnread(params: TrayUnreadParams): Promise<void>
}

/** Nhóm `link`: deep link meetmate:// và bấm thông báo. Trả hàm hủy đăng ký. */
export interface MeetmateLinkApi {
  onOpen(listener: (event: LinkOpen) => void): () => void
}

/**
 * Nhóm `capture`: thu âm hệ thống ở HOST_LOOPBACK. Gọi ngay trước `getDisplayMedia`; ngoài lượt cho phép này main
 * từ chối mọi yêu cầu chụp màn hình. Tham số sai thì main bỏ qua và `getDisplayMedia` bị từ chối.
 */
export interface MeetmateCaptureApi {
  allowLoopback(params: LoopbackAllowParams): Promise<void>
}

/** Các hàm preload công bố ở `window.meetmate`. Renderer không có cách nào khác để nói chuyện với main. */
export interface MeetmateApi {
  auth: MeetmateAuthApi
  notify: MeetmateNotifyApi
  tray: MeetmateTrayApi
  link: MeetmateLinkApi
  capture: MeetmateCaptureApi
}
