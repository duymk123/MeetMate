import type { IpcResult, MeetmateAuthApi } from '@shared/ipc'
import { ApiError } from '@/lib/api/errors'

/** Nhóm `auth` do preload công bố. Không có khi chạy ngoài Electron (test, trình duyệt). */
export function authBridge(): MeetmateAuthApi | undefined {
  return window.meetmate?.auth
}

/** Lấy giá trị của kênh invoke, lỗi thì ném ApiError mang `code` của main. */
export function unwrapIpc<T>(result: IpcResult<T>): T {
  if (result.ok) return result.value
  throw new ApiError(result.error)
}
