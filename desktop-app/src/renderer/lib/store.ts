import { useSyncExternalStore } from 'react'

// Kho state nhỏ theo mẫu external store của mục 17.3 COMMON-ARCHITECTURE, không thêm thư viện.
// Dùng cho state sống suốt phiên app (phiên đăng nhập, trạng thái kết nối realtime).
// Dữ liệu từ server để TanStack Query giữ, không chép vào đây.

export interface ReadableStore<T> {
  get(): T
  subscribe(listener: () => void): () => void
}

export interface Store<T> extends ReadableStore<T> {
  set(next: T): void
}

export function createStore<T>(initial: T): Store<T> {
  let state = initial
  const listeners = new Set<() => void>()
  return {
    get: () => state,
    set: (next) => {
      if (Object.is(next, state)) return
      state = next
      listeners.forEach((listener) => listener())
    },
    subscribe: (listener) => {
      listeners.add(listener)
      return () => {
        listeners.delete(listener)
      }
    },
  }
}

/** Đọc store trong component; component vẽ lại khi giá trị đổi. */
export function useStore<T>(store: ReadableStore<T>): T {
  return useSyncExternalStore(store.subscribe, store.get, store.get)
}
