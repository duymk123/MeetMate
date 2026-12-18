import type { MenuItemConstructorOptions } from 'electron'

// Khay hệ thống (mục "Cửa sổ, tray, thông báo" của desktop.md). Đóng cửa sổ chính thì app ẩn xuống đây và vẫn
// nhận thông báo; thoát hẳn qua mục "Thoát". Hàm ở đây không gọi Electron để test được.

export interface TrayMenuActions {
  open(): void
  openNotifications(): void
  logout(): void
  quit(): void
}

function countLabel(count: number): string {
  return count > 99 ? '99+' : String(count)
}

/** Chữ hiện khi rê chuột lên icon khay. */
export function trayTooltip(unread: number): string {
  return unread > 0 ? `MeetMate: ${countLabel(unread)} thông báo chưa đọc` : 'MeetMate'
}

/** Menu chuột phải của icon khay. "Đăng xuất" chỉ có khi đang đăng nhập (UC-AUTH-03). */
export function trayMenuTemplate(
  state: { signedIn: boolean; unread: number },
  actions: TrayMenuActions,
): MenuItemConstructorOptions[] {
  const items: MenuItemConstructorOptions[] = [
    { label: 'Mở MeetMate', click: () => actions.open() },
    {
      label: state.unread > 0 ? `Thông báo (${countLabel(state.unread)})` : 'Thông báo',
      enabled: state.signedIn,
      click: () => actions.openNotifications(),
    },
    { type: 'separator' },
  ]
  if (state.signedIn) items.push({ label: 'Đăng xuất', click: () => actions.logout() })
  items.push({ label: 'Thoát', click: () => actions.quit() })
  return items
}
