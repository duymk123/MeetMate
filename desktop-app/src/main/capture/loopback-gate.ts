// Lượt cho phép thu âm hệ thống ở HOST_LOOPBACK (mục "Thu âm" và "Cấu hình bảo mật Electron" của desktop.md).
// Renderer gọi `capture:loopback-allow` ngay trước `getDisplayMedia`. Trong lượt đó main cấp quyền `display-capture`
// và trả âm thanh hệ thống đúng một lần; ngoài lượt, mọi yêu cầu chụp màn hình bị từ chối.

export const LOOPBACK_WINDOW_MS = 10_000

export interface LoopbackGate {
  /** `capture:loopback-allow`: mở lượt cho phép trong LOOPBACK_WINDOW_MS. */
  allow(): void
  /** Đang trong lượt: dùng cho quyền `display-capture`, không làm hết lượt. */
  isOpen(): boolean
  /** Handler `getDisplayMedia`: dùng lượt rồi đóng. Trả false khi không có lượt hoặc lượt đã hết hạn. */
  take(): boolean
}

export function createLoopbackGate(now: () => number = Date.now, windowMs = LOOPBACK_WINDOW_MS): LoopbackGate {
  let openUntil = 0
  return {
    allow() {
      openUntil = now() + windowMs
    },
    isOpen() {
      return now() < openUntil
    },
    take() {
      const open = now() < openUntil
      openUntil = 0
      return open
    },
  }
}
