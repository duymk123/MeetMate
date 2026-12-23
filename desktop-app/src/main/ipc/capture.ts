// Kênh capture:* (bảng IPC của desktop.md). Kiểm nguồn gửi và tham số bằng Zod (DA-2). Tham số sai thì không mở lượt
// cho phép, `getDisplayMedia` sau đó bị từ chối.

import type { ZodType } from 'zod'
import { IPC, type ScreenChoice } from '../../shared/ipc'
import { loopbackAllowParamsSchema, screenAllowParamsSchema } from '../../shared/ipc-schemas'
import type { IpcHandlerRegistry } from './auth'

export interface CaptureIpcHandlers {
  /** Mở lượt cho phép thu âm hệ thống (LoopbackGate.allow). */
  allowLoopback(): void
  /** Màn hình đang cắm, chỉ có số thứ tự và kích thước. */
  screens(): ScreenChoice[]
  /** Mở lượt cho phép chia sẻ một màn hình (ScreenGate.allow). */
  allowScreen(screenId: string): void
  warn(message: string): void
}

export function registerCaptureIpc<E>(
  ipcMain: IpcHandlerRegistry<E>,
  handlers: CaptureIpcHandlers,
  isTrustedSender: (event: E) => boolean,
): void {
  const checkSender = (event: E): void => {
    if (!isTrustedSender(event)) throw new Error('Từ chối IPC từ trang không phải giao diện của app')
  }
  const register = <P>(channel: string, schema: ZodType<P>, allow: (params: P) => void): void => {
    ipcMain.handle(channel, (event, raw): void => {
      checkSender(event)
      const params = schema.safeParse(raw)
      if (params.success) allow(params.data)
      else handlers.warn(`Bỏ qua ${channel} sai tham số`)
    })
  }
  register(IPC.captureLoopbackAllow, loopbackAllowParamsSchema, () => handlers.allowLoopback())
  register(IPC.captureScreenAllow, screenAllowParamsSchema, ({ screenId }) => handlers.allowScreen(screenId))
  ipcMain.handle(IPC.captureScreens, (event) => {
    checkSender(event)
    return handlers.screens()
  })
}
