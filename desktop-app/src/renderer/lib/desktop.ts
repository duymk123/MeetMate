import type { MeetmateLinkApi, MeetmateNotifyApi, MeetmateTrayApi } from '@shared/ipc'

// Nhóm hàm preload công bố cho thông báo, khay, deep link (bảng IPC của desktop.md). Không có khi chạy ngoài
// Electron (test, trình duyệt): bên gọi bỏ qua. Màn hình không gọi trực tiếp, chỉ lib/notifications và lib/deep-links.

export function notifyBridge(): MeetmateNotifyApi | undefined {
  return window.meetmate?.notify
}

export function trayBridge(): MeetmateTrayApi | undefined {
  return window.meetmate?.tray
}

export function linkBridge(): MeetmateLinkApi | undefined {
  return window.meetmate?.link
}
