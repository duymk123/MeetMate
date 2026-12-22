import { IPC } from '../../shared/ipc'
import { quitGuardSchema } from '../../shared/ipc-schemas'
import type { IpcHandlerRegistry } from './auth'

/** Kênh app:quit-guard (bảng IPC của desktop.md). Tham số sai thì bỏ qua. */
export function registerQuitGuardIpc<E>(
  ipc: IpcHandlerRegistry<E>, trusted: (event: E) => boolean, set: (inMeeting: boolean) => void,
): void {
  ipc.handle(IPC.quitGuard, (event, raw): void => {
    if (!trusted(event)) throw new Error('Từ chối IPC từ trang không phải giao diện của app')
    const parsed = quitGuardSchema.safeParse(raw)
    if (parsed.success) set(parsed.data.inMeeting)
  })
}
