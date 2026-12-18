import type { LinkOpen } from '@shared/ipc'
import { linkBridge } from '@/lib/desktop'
import { createStore } from '@/lib/store'

// `link:open` từ main: deep link meetmate://, bấm thông báo Windows, mục "Thông báo" của khay. Nghe từ lúc tải
// trang (main.tsx) vì main gửi link mở app ngay khi trang tải xong, trước khi React vẽ. Router mở link ở
// app/layouts/root-layout.tsx.

const pending = createStore<LinkOpen | null>(null)

/** Gọi một lần ở main.tsx. Trả hàm hủy đăng ký. */
export function listenForLinks(): () => void {
  return linkBridge()?.onOpen((link) => pending.set(link)) ?? (() => undefined)
}

/** Lấy link đang chờ rồi xóa, để mỗi link chỉ mở một lần. */
export function takePendingLink(): LinkOpen | null {
  const link = pending.get()
  if (link) pending.set(null)
  return link
}

export function onPendingLink(listener: () => void): () => void {
  return pending.subscribe(listener)
}
