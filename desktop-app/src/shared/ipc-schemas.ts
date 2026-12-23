// Schema Zod của tham số IPC, main kiểm trước khi xử lý (DA-2). Kiểu và tên kênh ở ipc.ts.

import { z } from 'zod'

// auth:login. Email, mật khẩu theo LoginRequest của OpenAPI auth-service; `remember` là ô
// "Giữ đăng nhập trên máy này" của UC-AUTH-02 (A2).
export const loginParamsSchema = z.strictObject({
  email: z.email().max(254),
  password: z.string().max(128),
  remember: z.boolean(),
})
export type LoginParams = z.infer<typeof loginParamsSchema>

// auth:register. Theo RegisterRequest của OpenAPI auth-service (UC-AUTH-01 bước 6). Tên hiển thị để trống thì
// không gửi, auth-service lấy họ tên. Chính sách mật khẩu V02 do auth-service kiểm (WEAK_PASSWORD).
export const registerParamsSchema = z.strictObject({
  verificationToken: z.string().min(1).max(200),
  fullName: z.string().trim().min(2).max(100),
  displayName: z.string().trim().min(2).max(50).optional(),
  password: z.string().min(1).max(128),
})
export type RegisterParams = z.infer<typeof registerParamsSchema>

// notify:show. title, body theo Notification của OpenAPI notification-service; deepLink là `Notification.link`,
// main kiểm lại bằng parseDeepLink trước khi mở. Không có deepLink thì bấm chỉ mở cửa sổ, giữ nguyên trang đang xem
// (lời nhắc tập trung, UC-FOCUS-03). `silent`: không phát tiếng chuông. Không ghi giá trị ra log (P13).
export const notifyParamsSchema = z.strictObject({
  notificationId: z.guid().optional(),
  title: z.string().min(1).max(200),
  body: z.string().max(500),
  deepLink: z.string().max(512).optional(),
  silent: z.boolean().optional(),
})
export type NotifyParams = z.infer<typeof notifyParamsSchema>

// tray:unread. Số thông báo chưa đọc, từ `GET /notifications/unread-count` và `/user/queue/notifications`.
export const trayUnreadParamsSchema = z.strictObject({
  count: z.number().int().min(0).max(1_000_000),
})
export type TrayUnreadParams = z.infer<typeof trayUnreadParamsSchema>

// capture:loopback-allow. Ngay trước getDisplayMedia ở HOST_LOOPBACK (mục "Thu âm" của desktop.md): main cho phép
// đúng một lần trong ít giây. Main không biết cuộc họp có phải HOST_LOOPBACK không; `meetingId` chỉ để kiểm dạng.
export const loopbackAllowParamsSchema = z.strictObject({
  meetingId: z.guid(),
})
export type LoopbackAllowParams = z.infer<typeof loopbackAllowParamsSchema>

// capture:screen-allow. Ngay trước getDisplayMedia khi chia sẻ màn hình trong cuộc gọi (mục "Gọi video" của desktop.md).
// `screenId` lấy từ capture:screens.
export const screenAllowParamsSchema = z.strictObject({
  meetingId: z.guid(),
  screenId: z.string().regex(/^-?\d{1,20}$/),
})
export type ScreenAllowParams = z.infer<typeof screenAllowParamsSchema>

// focus:start. Lấy từ FocusSessionBundle của OpenAPI focus-service (UC-FOCUS-02 bước 2).
export const focusStartParamsSchema = z.strictObject({
  sessionId: z.guid(),
  catalogVersion: z.number().int(),
  appExceptions: z.array(z.string().max(50)).max(1_000),
})
export type FocusStartParams = z.infer<typeof focusStartParamsSchema>

const appCategorySchema = z.enum(['MEETING', 'WORK', 'SOCIAL', 'VIDEO', 'GAME', 'OTHER'])
export type AppCategory = z.infer<typeof appCategorySchema>

// catalog:update. AppCatalog của OpenAPI focus-service; trường main không dùng (displayName, version...) bị bỏ, không
// coi là sai, để server thêm trường thì bản desktop cũ vẫn chạy. Cũng là dạng của userData/app-catalog.json.
export const appCatalogSchema = z.object({
  catalogVersion: z.number().int(),
  items: z
    .array(
      z.object({
        itemKey: z.string().min(1).max(50),
        category: appCategorySchema,
        processNames: z.array(z.string().max(100)).max(20),
        windowTitleKeywords: z.array(z.string().max(100)).max(20),
      }),
    )
    .max(5_000),
})
export type AppCatalogParams = z.infer<typeof appCatalogSchema>

export const readPartSchema = z.strictObject({
  fileId: z.uuid(),
  offset: z.int().min(0).max(524288000),
  length: z.int().min(1).max(8 * 1024 * 1024),
})
export type ReadPartParams = z.infer<typeof readPartSchema>

// file:save. Biên bản xuất từ meeting-service (UC-SUM-06). Chỉ ba kiểu file của hợp đồng xuất; người dùng chọn chỗ lưu.
export const SAVE_TYPES = {
  'text/markdown': 'md',
  'application/vnd.openxmlformats-officedocument.wordprocessingml.document': 'docx',
  'application/pdf': 'pdf',
} as const
export const saveFileSchema = z.strictObject({
  suggestedName: z.string().trim().min(1).max(255),
  mimeType: z.enum(Object.keys(SAVE_TYPES) as [keyof typeof SAVE_TYPES, ...(keyof typeof SAVE_TYPES)[]]),
  bytes: z.instanceof(ArrayBuffer).refine((value) => value.byteLength > 0 && value.byteLength <= 50 * 1024 * 1024),
})
export type SaveFileParams = z.infer<typeof saveFileSchema>

// app:quit-guard. Phòng họp báo đang ở trong cuộc họp để main hỏi lại trước khi thoát hẳn.
export const quitGuardSchema = z.strictObject({ inMeeting: z.boolean() })
export type QuitGuardParams = z.infer<typeof quitGuardSchema>
