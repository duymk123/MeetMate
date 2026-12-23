import { createLoopbackGate, LOOPBACK_WINDOW_MS } from './loopback-gate'

// Lượt cho phép chia sẻ màn hình trong cuộc gọi (mục "Gọi video" của desktop.md, UC-MEET-05 A7). Renderer gọi
// `capture:screen-allow` với màn hình người dùng vừa chọn, ngay trước `getDisplayMedia`. Main trả đúng màn hình đó một
// lần; ngoài lượt thì từ chối.

export interface ScreenGate {
  /** `capture:screen-allow`: mở lượt cho đúng màn hình này. */
  allow(screenId: string): void
  isOpen(): boolean
  /** Handler `getDisplayMedia`: lấy màn hình đã chọn rồi đóng lượt. `null` khi không có lượt hoặc lượt đã hết hạn. */
  take(): string | null
}

export function createScreenGate(now: () => number = Date.now, windowMs = LOOPBACK_WINDOW_MS): ScreenGate {
  const gate = createLoopbackGate(now, windowMs)
  let chosen: string | null = null
  return {
    allow(screenId) {
      chosen = screenId
      gate.allow()
    },
    isOpen: () => gate.isOpen(),
    take() {
      const screenId = gate.take() ? chosen : null
      chosen = null
      return screenId
    },
  }
}
