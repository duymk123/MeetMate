import type { SignalType } from '@/lib/api/focus'
import { notifyBridge } from '@/lib/desktop'
import type { FocusEngineEvent } from '@/lib/focus/engine'
import { createStore } from '@/lib/store'

// Lời nhắc riêng khi tín hiệu tới ngưỡng nhắc (UC-FOCUS-03): thông báo Windows và thanh ở đầu app, thấy ở mọi màn hình. Chỉ chạy
// trên máy người được nhắc, không gọi server (FE-3).

/** Không nêu tên ứng dụng đang mở: thông báo Windows có thể hiện lúc người dùng đang chia sẻ màn hình. */
export const NUDGE_MESSAGES: Record<SignalType, string> = {
  S1_OFF_MEETING_APP: 'Bạn đang mở ứng dụng ngoài cuộc họp. Quay lại cuộc họp nhé',
  S2_ABSENT: 'Camera không thấy bạn. Quay lại cuộc họp nhé',
  S3_NOT_LOOKING: 'Bạn đang không nhìn màn hình. Quay lại cuộc họp nhé',
  S4_IDLE_SILENT: 'Bạn không thao tác và không nói đã lâu. Nếu vẫn đang nghe, hãy bấm "Tôi đang nghe" trong MeetMate',
}

/** Tín hiệu đã thành cảnh báo. */
export const WARNING_MESSAGES: Record<SignalType, string> = {
  S1_OFF_MEETING_APP: 'Bạn đang mở ứng dụng ngoài cuộc họp. Cảnh báo được ghi vào báo cáo của bạn',
  S2_ABSENT: 'Camera không thấy bạn. Cảnh báo được ghi vào báo cáo của bạn',
  S3_NOT_LOOKING: 'Bạn đang không nhìn màn hình. Cảnh báo được ghi vào báo cáo của bạn',
  S4_IDLE_SILENT: 'Bạn không thao tác và không nói đã lâu. Cảnh báo được ghi vào báo cáo của bạn',
}

const SOUND_KEY = 'meetmate.focus.nudgeSound'
const SOUND_OFF = 'off'

/** Tiếng chuông của lời nhắc, mặc định bật (UC-FOCUS-03 A2). Lưu trên máy, không theo tài khoản. */
export function isNudgeSoundOn(): boolean {
  try {
    return localStorage.getItem(SOUND_KEY) !== SOUND_OFF
  } catch {
    return true
  }
}

export function setNudgeSoundOn(on: boolean): void {
  try {
    if (on) localStorage.removeItem(SOUND_KEY)
    else localStorage.setItem(SOUND_KEY, SOUND_OFF)
  } catch {
    // localStorage bị chặn: lần sau dùng mặc định.
  }
}

/** Tín hiệu đang được nhắc, theo thứ tự nhắc. Khung app hiện bằng `FocusNudges`. */
export const activeNudges = createStore<readonly SignalType[]>([])
/** Trong số đó, tín hiệu đã thành cảnh báo và chưa kết thúc. */
export const activeWarnings = createStore<readonly SignalType[]>([])

/** Đưa mọi sự kiện engine trả về vào đây; sự kiện không phải lời nhắc được bỏ qua. */
export function showNudges(events: readonly FocusEngineEvent[]): void {
  for (const event of events) {
    if (event.type === 'WARNING_RAISED' || event.type === 'WARNING_ENDED') {
      const open = activeWarnings.get().filter((signal) => signal !== event.signal)
      activeWarnings.set(event.type === 'WARNING_RAISED' ? [...open, event.signal] : open)
    }
    if (event.type !== 'NUDGE' && event.type !== 'NUDGE_CLEARED') continue
    const others = activeNudges.get().filter((signal) => signal !== event.signal)
    if (event.type === 'NUDGE_CLEARED') {
      activeNudges.set(others)
      continue
    }
    activeNudges.set([...others, event.signal])
    const warned = events.some(({ type, signal }) => type === 'WARNING_RAISED' && signal === event.signal)
    void notifyBridge()?.show({
      title: warned ? 'Cảnh báo tập trung' : 'Nhắc tập trung',
      body: (warned ? WARNING_MESSAGES : NUDGE_MESSAGES)[event.signal],
      silent: !isNudgeSoundOn(),
    })
  }
}
