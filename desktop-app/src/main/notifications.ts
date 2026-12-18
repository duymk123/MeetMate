import type { LinkOpen, NotifyParams } from '../shared/ipc'
import { parseDeepLink } from '../shared/deep-link'

// Thông báo Windows (UC-NOTI-01 bước 4, 5). Renderer quyết định có hiện hay không (cửa sổ đang được chọn, tùy
// chọn `osNotification`, A3); main chỉ hiện và báo lại khi người dùng bấm.

/** Phần của Electron Notification cần dùng; test truyền bản giả. */
export interface NotificationLike {
  on(event: 'click' | 'close', listener: () => void): void
  show(): void
}

export interface NotifierOptions {
  create(options: { title: string; body: string }): NotificationLike
  isSupported(): boolean
  /** Người dùng bấm thông báo: mở cửa sổ và gửi `link:open`. */
  onClick(link: LinkOpen): void
}

export interface Notifier {
  show(params: NotifyParams): void
}

/** Giữ tham chiếu tới thông báo đang hiện, để sự kiện click không mất khi bị dọn rác. Giữ tối đa chừng này. */
const MAX_LIVE = 50

/** Link sai thì bấm vẫn mở SCR-18 để người dùng xem thông báo đó. */
const FALLBACK_PATH = '/notifications'

export function createNotifier(options: NotifierOptions): Notifier {
  const live = new Set<NotificationLike>()
  return {
    show(params) {
      if (!options.isSupported()) return
      const path = parseDeepLink(params.deepLink) ?? FALLBACK_PATH
      const notification = options.create({ title: params.title, body: params.body })
      live.add(notification)
      if (live.size > MAX_LIVE) {
        const oldest = live.values().next().value
        if (oldest) live.delete(oldest)
      }
      notification.on('click', () => {
        live.delete(notification)
        options.onClick(params.notificationId ? { path, notificationId: params.notificationId } : { path })
      })
      notification.on('close', () => live.delete(notification))
      notification.show()
    },
  }
}
