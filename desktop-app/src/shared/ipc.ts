// Hợp đồng IPC dùng chung cho main, preload, renderer (mục "IPC" của desktop.md).
// Mọi kênh có dạng <miền>:<việc>. Tham số kiểm bằng Zod ở main trước khi xử lý (DA-2); schema ở ipc-schemas.ts
// để preload chỉ gói tên kênh, không gói Zod.
// Muốn thêm kênh khác bảng IPC trong desktop.md thì sửa desktop.md trước, trong cùng PR.

import type {
  AppCatalogParams,
  AppCategory,
  FocusStartParams,
  LoginParams,
  LoopbackAllowParams,
  NotifyParams,
  QuitGuardParams,
  RegisterParams,
  ScreenAllowParams,
  SaveFileParams,
  TrayUnreadParams,
} from './ipc-schemas'

export type {
  AppCatalogParams,
  AppCategory,
  FocusStartParams,
  LoginParams,
  LoopbackAllowParams,
  NotifyParams,
  QuitGuardParams,
  RegisterParams,
  ScreenAllowParams,
  SaveFileParams,
  TrayUnreadParams,
}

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
  pickRecording: 'file:pick-recording',
  readPart: 'file:read-part',
  fileSave: 'file:save',
  quitGuard: 'app:quit-guard',
  captureLoopbackAllow: 'capture:loopback-allow',
  captureScreens: 'capture:screens',
  captureScreenAllow: 'capture:screen-allow',
  focusStart: 'focus:start',
  focusStop: 'focus:stop',
  focusForeground: 'focus:foreground',
  focusIdle: 'focus:idle',
  catalogUpdate: 'catalog:update',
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

/** Một màn hình đang cắm. Chỉ có kích thước tính bằng điểm ảnh thật, không có ảnh hay tên cửa sổ (BR-FOCUS-01). */
export interface ScreenChoice {
  screenId: string
  width: number
  height: number
  /** Màn hình chính của Windows, luôn đứng đầu danh sách. */
  primary: boolean
}

/**
 * Nhóm `capture`: thu âm hệ thống ở HOST_LOOPBACK (`allowLoopback`) và chia sẻ màn hình trong cuộc gọi (`allowScreen`).
 * Gọi ngay trước `getDisplayMedia`; ngoài lượt cho phép này main từ chối mọi yêu cầu chụp màn hình. Tham số sai thì
 * main bỏ qua và `getDisplayMedia` bị từ chối.
 */
export interface MeetmateCaptureApi {
  allowLoopback(params: LoopbackAllowParams): Promise<void>
  screens(): Promise<ScreenChoice[]>
  allowScreen(params: ScreenAllowParams): Promise<void>
}

/**
 * `focus:foreground`: cửa sổ đang mở sau khi main phân loại. Không có tiêu đề cửa sổ, tên tiến trình (BR-FOCUS-01).
 * `at` là epoch ms theo đồng hồ máy; renderer cộng độ lệch với server.
 */
export interface ForegroundSample {
  at: number
  /** UNKNOWN: không đọc được cửa sổ (UC-FOCUS-02 E2). UNLISTED: đọc được nhưng không có trong danh mục. */
  kind: 'MEETING' | 'ALLOWED' | 'RESTRICTED' | 'UNLISTED' | 'UNKNOWN'
  category: AppCategory | null
  /** Khóa mục danh mục, ví dụ "youtube". */
  itemKey: string | null
  /** Nhận ra mục danh mục bằng gì, để tính độ tin cậy của S1. `null` khi không có mục. */
  matchedBy: 'PROCESS' | 'TITLE' | null
}

/** `focus:idle`: số giây không chạm chuột, phím. `locked`: màn hình đang khóa. */
export interface IdleSample {
  at: number
  idleSeconds: number
  locked: boolean
}

/** `started` sai khi main chưa có danh mục đúng `catalogVersion`: gọi `updateCatalog` rồi `start` lại. */
export interface FocusStartResult {
  started: boolean
}

/**
 * Nhóm `focus`: main đọc cửa sổ đang mở và thời gian không thao tác mỗi 2 giây, từ `start` tới `stop`. Main tự dừng
 * khi đăng xuất hoặc trang của app bị đóng, tải lại.
 */
export interface MeetmateFocusApi {
  start(params: FocusStartParams): Promise<IpcResult<FocusStartResult>>
  stop(): Promise<void>
  /** `catalog:update`: main lưu danh mục trên máy để lần sau không phải tải. Danh mục sai thì main bỏ qua. */
  updateCatalog(catalog: AppCatalogParams): Promise<void>
  onForeground(listener: (sample: ForegroundSample) => void): () => void
  onIdle(listener: (sample: IdleSample) => void): () => void
}

/** Các hàm preload công bố ở `window.meetmate`. Renderer không có cách nào khác để nói chuyện với main. */
export type RecordingFile = { fileId: string; name: string; sizeBytes: number }

export interface MeetmateFileApi {
  pickRecording(): Promise<IpcResult<RecordingFile | null>>
  readPart(params: import('./ipc-schemas').ReadPartParams): Promise<IpcResult<ArrayBuffer>>
  /** Mở hộp thoại lưu file của Windows (UC-SUM-06 bước 3). `saved` sai khi người dùng đóng hộp thoại. */
  save(params: SaveFileParams): Promise<IpcResult<{ saved: boolean }>>
}

/** Nhóm `app`: báo main đang trong cuộc họp để hỏi lại khi thoát hẳn. */
export interface MeetmateAppApi {
  setQuitGuard(params: QuitGuardParams): Promise<void>
}

export interface MeetmateApi {
  app: MeetmateAppApi
  file: MeetmateFileApi
  auth: MeetmateAuthApi
  notify: MeetmateNotifyApi
  tray: MeetmateTrayApi
  link: MeetmateLinkApi
  capture: MeetmateCaptureApi
  focus: MeetmateFocusApi
}
