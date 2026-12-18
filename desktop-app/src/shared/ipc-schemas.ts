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
