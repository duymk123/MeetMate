// Kênh auth:* (bảng IPC của desktop.md). Kiểm nguồn gửi và tham số bằng Zod trước khi gọi AuthManager (DA-2).
// Lỗi trả trong giá trị (IpcResult) để renderer đọc được `code`. Không ghi tham số ra log: có mật khẩu.

import type { z } from 'zod'
import { IPC, type AccessToken, type IpcError, type IpcResult, type LoginResult } from '../../shared/ipc'
import { loginParamsSchema, registerParamsSchema } from '../../shared/ipc-schemas'
import { AuthRequestError } from '../auth/auth-client'
import type { AuthManager } from '../auth/auth-manager'

/** Phần ipcMain cần dùng; test truyền bản giả. */
export interface IpcHandlerRegistry<E> {
  handle(channel: string, listener: (event: E, ...args: unknown[]) => unknown): void
}

function toIpcError(error: unknown): IpcError {
  if (error instanceof AuthRequestError) return error.details
  return { code: 'INTERNAL_ERROR', status: 0 }
}

/** Chỉ đưa tên trường và mã lỗi, không đưa giá trị đã nhập. */
function validationError(error: z.ZodError): IpcError {
  return {
    code: 'VALIDATION_ERROR',
    status: 400,
    fieldErrors: error.issues.map((issue) => ({ field: issue.path.join('.'), code: issue.code })),
  }
}

export function registerAuthIpc<E>(
  ipcMain: IpcHandlerRegistry<E>,
  manager: AuthManager,
  isTrustedSender: (event: E) => boolean,
): void {
  const guard = (event: E): void => {
    if (!isTrustedSender(event)) throw new Error('Từ chối IPC từ trang không phải giao diện của app')
  }

  ipcMain.handle(IPC.authLogin, async (event, raw): Promise<IpcResult<LoginResult>> => {
    guard(event)
    const parsed = loginParamsSchema.safeParse(raw)
    if (!parsed.success) return { ok: false, error: validationError(parsed.error) }
    try {
      return { ok: true, value: await manager.login(parsed.data) }
    } catch (error) {
      return { ok: false, error: toIpcError(error) }
    }
  })

  ipcMain.handle(IPC.authRegister, async (event, raw): Promise<IpcResult<LoginResult>> => {
    guard(event)
    const parsed = registerParamsSchema.safeParse(raw)
    if (!parsed.success) return { ok: false, error: validationError(parsed.error) }
    try {
      return { ok: true, value: await manager.register(parsed.data) }
    } catch (error) {
      return { ok: false, error: toIpcError(error) }
    }
  })

  ipcMain.handle(IPC.authAccessToken, async (event): Promise<IpcResult<AccessToken | null>> => {
    guard(event)
    try {
      return { ok: true, value: await manager.getAccessToken() }
    } catch (error) {
      return { ok: false, error: toIpcError(error) }
    }
  })

  ipcMain.handle(IPC.authLogout, async (event): Promise<void> => {
    guard(event)
    await manager.logout()
  })
}
