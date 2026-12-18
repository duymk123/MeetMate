import type { LinkOpen } from '../shared/ipc'

// Chuyển `link:open` tới trang của cửa sổ chính. Link đến lúc trang chưa tải xong (mở app từ link, trang đang tải
// lại) thì giữ lại, gửi khi trang tải xong. Chỉ giữ link mới nhất: bấm hai link liền thì mở link sau.
//
// Trang chỉ coi là mất khi cửa sổ tải tài liệu mới (`did-navigate`), renderer chết hoặc cửa sổ đóng. Không dựa vào
// `did-start-loading`: Electron phát sự kiện này cả khi đổi hash (HashRouter) mà không phát lại `did-finish-load`.

export interface LinkRelay {
  /** `did-finish-load`: trang nhận được `link:open`, gửi link đang chờ. */
  pageLoaded(): void
  /** `did-navigate`, `render-process-gone`, `closed`: giữ link tới lần tải sau. */
  pageGone(): void
  open(link: LinkOpen): void
}

export function createLinkRelay(send: (link: LinkOpen) => void): LinkRelay {
  let ready = false
  let pending: LinkOpen | null = null
  return {
    pageLoaded() {
      ready = true
      if (!pending) return
      const link = pending
      pending = null
      send(link)
    },
    pageGone() {
      ready = false
    },
    open(link) {
      if (ready) send(link)
      else pending = link
    },
  }
}
