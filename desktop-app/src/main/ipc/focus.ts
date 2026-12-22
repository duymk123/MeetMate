// Kênh focus:start, focus:stop, catalog:update (bảng IPC của desktop.md). Kiểm nguồn gửi và tham số bằng Zod (DA-2).

import { IPC, type AppCatalogParams, type FocusStartParams, type FocusStartResult, type IpcResult } from '../../shared/ipc'
import { appCatalogSchema, focusStartParamsSchema } from '../../shared/ipc-schemas'
import type { IpcHandlerRegistry } from './auth'

export interface FocusIpcHandlers {
  /** `false` khi chưa có danh mục đúng phiên bản. */
  start(params: FocusStartParams): Promise<boolean>
  stop(): void
  updateCatalog(catalog: AppCatalogParams): Promise<void>
  warn(message: string): void
}

export function registerFocusIpc<E>(
  ipcMain: IpcHandlerRegistry<E>,
  handlers: FocusIpcHandlers,
  isTrustedSender: (event: E) => boolean,
): void {
  const guard = (event: E): void => {
    if (!isTrustedSender(event)) throw new Error('Từ chối IPC từ trang không phải giao diện của app')
  }

  ipcMain.handle(IPC.focusStart, async (event, raw): Promise<IpcResult<FocusStartResult>> => {
    guard(event)
    const parsed = focusStartParamsSchema.safeParse(raw)
    if (!parsed.success) {
      handlers.warn('Bỏ qua focus:start sai tham số')
      return { ok: false, error: { code: 'VALIDATION_ERROR', status: 400 } }
    }
    return { ok: true, value: { started: await handlers.start(parsed.data) } }
  })

  ipcMain.handle(IPC.focusStop, (event): void => {
    guard(event)
    handlers.stop()
  })

  ipcMain.handle(IPC.catalogUpdate, async (event, raw): Promise<void> => {
    guard(event)
    const parsed = appCatalogSchema.safeParse(raw)
    if (!parsed.success) {
      handlers.warn('Bỏ qua catalog:update sai tham số')
      return
    }
    await handlers.updateCatalog(parsed.data)
  })
}
