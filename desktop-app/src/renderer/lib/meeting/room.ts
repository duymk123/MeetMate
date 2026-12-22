import { meetingsApi, type RoomMedia } from '@/lib/api/meetings'
import { ApiError } from '@/lib/api/errors'
import { session } from '@/lib/auth/session'
import { setQuitGuard } from '@/lib/desktop'
import { focusMonitor } from '@/lib/focus/monitor'
import { setActiveMeeting } from '@/lib/notifications/active-meeting'
import { createStore, type ReadableStore } from '@/lib/store'

// Phòng họp tôi đang ở trong (UC-MEET-05). Sống suốt phiên app, không theo màn hình: người dùng mở màn hình khác thì
// vẫn gửi heartbeat và vẫn được tính là đang trong phòng. Rời phòng, cuộc họp kết thúc hoặc đăng xuất thì dừng.

export type Room = { meetingId: string; title: string; live: boolean }

const DEFAULT_HEARTBEAT_SECONDS = 30
const store = createStore<Room | null>(null)
let timer: number | undefined
let endSessionWatch: (() => void) | undefined
let endCameraWatch: (() => void) | undefined

/** Mic, camera của MeetMate trên máy này, gửi kèm heartbeat để người trong phòng thấy (UC-MEET-05 A6). */
const MEDIA_OFF: RoomMedia = { micOn: false, cameraOn: false }
let media = MEDIA_OFF
let mic: { meetingId: string; on: boolean } | null = null
/** Heartbeat đang gửi; đổi mic trong lúc đó thì gửi thêm một lần sau, để server không nhận ngược thứ tự. */
let beating = false
let beatAgain = false

export const currentRoom: ReadableStore<Room | null> = store

async function beat(): Promise<void> {
  if (beating) {
    beatAgain = true
    return
  }
  beating = true
  try {
    do {
      beatAgain = false
      const meetingId = store.get()?.meetingId
      if (!meetingId) return
      try {
        await meetingsApi.heartbeat(meetingId, media)
      } catch (error) {
        // Đã rời, bị xóa khỏi cuộc họp hoặc cuộc họp kết thúc. Mất mạng thì chờ nhịp sau (A4).
        if (error instanceof ApiError && [404, 409].includes(error.status) && store.get()?.meetingId === meetingId) closeRoom()
      }
    } while (beatAgain)
  } finally {
    beating = false
  }
}

/** Tính lại trạng thái mic, camera; đổi thì báo server ngay, không chờ nhịp 30 giây. */
function refreshMedia(): void {
  const meetingId = store.get()?.meetingId
  if (!meetingId) return
  const focus = focusMonitor.state.get()
  const next: RoomMedia = {
    micOn: mic?.meetingId === meetingId && mic.on,
    cameraOn: focus.meetingId === meetingId && focus.camera && focus.cameraStream !== null,
  }
  if (next.micOn === media.micOn && next.cameraOn === media.cameraOn) return
  media = next
  void beat()
}

/** SCR-11 báo MeetMate có đang gửi âm thanh từ máy này không. Gọi trước khi phòng mở cũng được. */
export function setRoomMic(meetingId: string, on: boolean): void {
  mic = { meetingId, on }
  refreshMedia()
}

/** Gọi khi server cho biết tôi đang `JOINED`. Gọi lặp với cùng cuộc họp chỉ cập nhật tiêu đề, trạng thái. */
export function openRoom(room: Room, heartbeatSeconds = DEFAULT_HEARTBEAT_SECONDS): void {
  const current = store.get()
  if (current?.meetingId === room.meetingId) {
    if (current.title !== room.title || current.live !== room.live) store.set(room)
    return
  }
  closeRoom()
  store.set(room)
  setActiveMeeting(room.meetingId)
  setQuitGuard(true)
  timer = window.setInterval(() => void beat(), heartbeatSeconds * 1000)
  endCameraWatch = focusMonitor.state.subscribe(refreshMedia)
  // Mở lại app giữa họp: server còn giữ trạng thái mic, camera của lần chạy trước.
  refreshMedia()
  if (media === MEDIA_OFF) void beat()
  endSessionWatch = session.subscribe(() => {
    if (session.get().status === 'anonymous') closeRoom()
  })
}

/** Dừng heartbeat trên máy này, không gọi server. Có `meetingId` thì chỉ đóng khi đúng phòng đó. */
export function closeRoom(meetingId?: string): void {
  const current = store.get()
  if (!current || (meetingId && current.meetingId !== meetingId)) return
  window.clearInterval(timer)
  endSessionWatch?.()
  endCameraWatch?.()
  media = MEDIA_OFF
  store.set(null)
  setActiveMeeting(null)
  setQuitGuard(false)
}

/** Nút "Rời phòng" (UC-MEET-05 A3), và lúc đăng xuất giữa họp (UC-AUTH-03 A1). */
export async function leaveRoom(meetingId: string): Promise<void> {
  await meetingsApi.leave(meetingId)
  closeRoom(meetingId)
}
