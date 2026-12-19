// Kênh capture:loopback-allow (bảng IPC của desktop.md). Kiểm nguồn gửi và tham số bằng Zod (DA-2). Tham số sai
// thì không mở lượt cho phép, `getDisplayMedia` sau đó bị từ chối.

import { IPC } from '../../shared/ipc'
import { loopbackAllowParamsSchema } from '../../shared/ipc-schemas'
import type { IpcHandlerRegistry } from './auth'

export interface CaptureIpcHandlers {
  /** Mở lượt cho phép thu âm hệ thống (LoopbackGate.allow). */
  allowLoopback(): void
  warn(message: string): void
}

export function registerCaptureIpc<E>(
  ipcMain: IpcHandlerRegistry<E>,
  handlers: CaptureIpcHandlers,
  isTrustedSender: (event: E) => boolean,
): void {
  ipcMain.handle(IPC.captureLoopbackAllow, (event, raw): void => {
    if (!isTrustedSender(event)) throw new Error('Từ chối IPC từ trang không phải giao diện của app')
    if (!loopbackAllowParamsSchema.safeParse(raw).success) {
      handlers.warn('Bỏ qua capture:loopback-allow sai tham số')
      return
    }
    handlers.allowLoopback()
  })
}
