// Kênh notify:show, tray:unread (bảng IPC của desktop.md). Kiểm nguồn gửi và tham số bằng Zod (DA-2). Tham số
// sai thì bỏ qua và ghi cảnh báo, không ghi giá trị: tiêu đề, nội dung thông báo là dữ liệu người dùng (P13).

import { IPC, type NotifyParams } from '../../shared/ipc'
import { notifyParamsSchema, trayUnreadParamsSchema } from '../../shared/ipc-schemas'
import type { IpcHandlerRegistry } from './auth'

export interface NotifyIpcHandlers {
  showNotification(params: NotifyParams): void
  setUnread(count: number): void
  warn(message: string): void
}

export function registerNotifyIpc<E>(
  ipcMain: IpcHandlerRegistry<E>,
  handlers: NotifyIpcHandlers,
  isTrustedSender: (event: E) => boolean,
): void {
  const guard = (event: E): void => {
    if (!isTrustedSender(event)) throw new Error('Từ chối IPC từ trang không phải giao diện của app')
  }

  ipcMain.handle(IPC.notifyShow, (event, raw): void => {
    guard(event)
    const parsed = notifyParamsSchema.safeParse(raw)
    if (!parsed.success) {
      handlers.warn('Bỏ qua notify:show sai tham số')
      return
    }
    handlers.showNotification(parsed.data)
  })

  ipcMain.handle(IPC.trayUnread, (event, raw): void => {
    guard(event)
    const parsed = trayUnreadParamsSchema.safeParse(raw)
    if (!parsed.success) {
      handlers.warn('Bỏ qua tray:unread sai tham số')
      return
    }
    handlers.setUnread(parsed.data.count)
  })
}
