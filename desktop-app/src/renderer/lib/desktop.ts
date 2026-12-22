import type {
  MeetmateCaptureApi,
  MeetmateFocusApi,
  MeetmateLinkApi,
  MeetmateNotifyApi,
  MeetmateTrayApi,
} from '@shared/ipc'

// Nhóm hàm preload công bố cho thông báo, khay, deep link, thu âm hệ thống, giám sát tập trung (bảng IPC của
// desktop.md). Không có khi chạy ngoài Electron (test, trình duyệt): bên gọi bỏ qua. Màn hình không gọi trực tiếp, chỉ
// lib/notifications, lib/deep-links, lib/focus và audio/.

export function notifyBridge(): MeetmateNotifyApi | undefined {
  return window.meetmate?.notify
}

export function trayBridge(): MeetmateTrayApi | undefined {
  return window.meetmate?.tray
}

export function linkBridge(): MeetmateLinkApi | undefined {
  return window.meetmate?.link
}

export function captureBridge(): MeetmateCaptureApi | undefined {
  return window.meetmate?.capture
}

export function focusBridge(): MeetmateFocusApi | undefined {
  return window.meetmate?.focus
}

/** Báo main đang trong phòng họp, để hỏi lại khi thoát app. Ngoài Electron thì bỏ qua. */
export function setQuitGuard(inMeeting: boolean): void {
  void window.meetmate?.app?.setQuitGuard({ inMeeting }).catch(() => undefined)
}

export function fileBridge() {
  const bridge = window.meetmate?.file
  if (!bridge) throw new Error('Hãy mở ứng dụng MeetMate trên máy tính để chọn file.')
  return bridge
}
