import { useCallback, useRef, useState } from 'react'
import { toast } from 'sonner'
import { hasRole, session, type SessionState } from '@/lib/auth/session'
import { useStore } from '@/lib/store'
import type { Role } from '@/types'

// Hook dùng chung của renderer (mục 17.3 COMMON-ARCHITECTURE). Hook TanStack Query của từng miền
// đặt cạnh màn hình của miền đó, gọi hàm trong lib/api.

export function useSession(): SessionState {
  return useStore(session)
}

/** Chỉ để ẩn menu, nút theo vai trò. Backend mới quyết định quyền. */
export function useHasRole(role: Role): boolean {
  return hasRole(useSession(), role)
}

/**
 * Chạy một thao tác ghi: chặn bấm đúp, `busy` để khóa nút, lỗi hiện bằng toast theo `code` (mục 17.5 COMMON-ARCHITECTURE).
 * Trả undefined khi đang chạy dở hoặc thao tác lỗi.
 */
export function useAction() {
  const [busy, setBusy] = useState(false)
  const lock = useRef(false)
  const run = useCallback(async <T>(action: () => Promise<T>, onSuccess?: (value: T) => void): Promise<T | undefined> => {
    if (lock.current) return undefined
    lock.current = true
    setBusy(true)
    try {
      const value = await action()
      onSuccess?.(value)
      return value
    } catch (error) {
      toast.error(error instanceof Error ? error.message : 'Chưa thể thực hiện thao tác.')
      return undefined
    } finally {
      lock.current = false
      setBusy(false)
    }
  }, [])
  return { busy, run }
}
