import { meetingsApi, type RoomMedia } from '@/lib/api/meetings'
import { ApiError } from '@/lib/api/errors'
import { session } from '@/lib/auth/session'
import { call } from '@/lib/call/call'
import { setQuitGuard } from '@/lib/desktop'
import { focusMonitor } from '@/lib/focus/monitor'
import { createLiveMic, MIC_IDLE, type LiveMic, type LiveMicState } from '@/lib/live/microphone'
import { setActiveMeeting } from '@/lib/notifications/active-meeting'
import { createStore, type ReadableStore } from '@/lib/store'

// Phòng họp tôi đang ở trong (UC-MEET-05). Sống suốt phiên app, không theo màn hình: người dùng mở màn hình khác thì
// vẫn gửi heartbeat và vẫn được tính là đang trong phòng. Rời phòng, cuộc họp kết thúc hoặc đăng xuất thì dừng.
// Họp trong MeetMate (`inApp`, C18) thì cuộc gọi và mic phiên âm cũng sống theo phòng.

export type Room = { meetingId: string; title: string; live: boolean; inApp?: boolean }

const DEFAULT_HEARTBEAT_SECONDS = 30
const store = createStore<Room | null>(null)
let timer: number | undefined
let endSessionWatch: (() => void) | undefined
let endCameraWatch: (() => void) | undefined
let endCallWatch: (() => void) | undefined

/** Mic, camera của MeetMate trên máy này, gửi kèm heartbeat để người trong phòng thấy (UC-MEET-05 A6). */
const MEDIA_OFF: RoomMedia = { micOn: false, cameraOn: false }
let media = MEDIA_OFF
let mic: { meetingId: string; on: boolean } | null = null
/** Heartbeat đang gửi; đổi mic trong lúc đó thì gửi thêm một lần sau, để server không nhận ngược thứ tự. */
let beating = false
let beatAgain = false

export const currentRoom: ReadableStore<Room | null> = store

const lostStore = createStore<string | null>(null)

/** Cuộc họp mà server vừa báo tôi không còn trong phòng (bị xóa, mất mạng quá 2 phút, đã kết thúc). Vào lại thì xóa. */
export const lostRoom: ReadableStore<string | null> = lostStore

const recordingStore = createStore<LiveMicState>(MIC_IDLE)
let recorder: LiveMic | undefined

/** Mic gửi tới phiên âm của phòng họp trong MeetMate. */
export const recording: ReadableStore<LiveMicState> = recordingStore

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
        if (error instanceof ApiError && [404, 409].includes(error.status) && store.get()?.meetingId === meetingId) {
          closeRoom()
          lostStore.set(meetingId)
        }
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
  const next = store.get()?.inApp ? callMedia() : outsideMedia(meetingId)
  if (next.micOn === media.micOn && next.cameraOn === media.cameraOn) return
  media = next
  void beat()
}

function outsideMedia(meetingId: string): RoomMedia {
  const focus = focusMonitor.state.get()
  return {
    micOn: mic?.meetingId === meetingId && mic.on,
    cameraOn: focus.meetingId === meetingId && focus.camera && focus.cameraStream !== null,
  }
}

/** Họp trong MeetMate: mic tới người khác hoặc tới phiên âm, camera của cuộc gọi. Camera giám sát không tính. */
function callMedia(): RoomMedia {
  const { micOn, micSending, cameraOn } = call.state.get()
  return { micOn: micOn && (micSending || recordingStore.get().sending), cameraOn }
}

function startCall({ meetingId, live }: Room): void {
  const userId = session.get().user?.userId ?? ''
  const mine = createLiveMic({ meetingId, userId, state: recordingStore, keepAlive: true })
  recorder = mine
  call.join(meetingId)
  let { micOn, ended } = call.state.get()
  const offCall = call.state.subscribe(() => {
    const next = call.state.get()
    // Một nút mic cho cả cuộc gọi và phiên âm.
    if (next.micOn !== micOn) {
      micOn = next.micOn
      mine.setMuted(!micOn)
    }
    // Bị đưa ra hoặc phòng gọi bị đóng: hỏi server ngay xem mình còn ở trong phòng không.
    if (next.ended !== ended) {
      ended = next.ended
      if (ended) void beat()
    }
    refreshMedia()
  })
  const offRecording = recordingStore.subscribe(refreshMedia)
  endCallWatch = () => {
    offCall()
    offRecording()
  }
  if (live) mine.start()
}

function endCall(): void {
  if (!recorder) return
  endCallWatch?.()
  recorder.dispose()
  recorder = undefined
  recordingStore.set(MIC_IDLE)
  call.leave()
}

/** Vừa vào SCR-11, vừa đồng ý lại điều khoản, hoặc bấm "Ghi lại": phiên âm và cuộc gọi chạy tiếp nếu đang dừng. */
export function resumeRecording(): void {
  recorder?.start()
  if (call.state.get().errorCode === 'CONSENT_REQUIRED') call.retry()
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
    const { title, live, inApp } = current
    if (title !== room.title || live !== room.live || !!inApp !== !!room.inApp) store.set(room)
    // Chủ trì đổi nơi họp trước giờ.
    if (!!inApp !== !!room.inApp) {
      if (room.inApp) startCall(room)
      else endCall()
      refreshMedia()
    }
    return
  }
  closeRoom()
  lostStore.set(null)
  store.set(room)
  setActiveMeeting(room.meetingId)
  setQuitGuard(true)
  timer = window.setInterval(() => void beat(), heartbeatSeconds * 1000)
  endCameraWatch = focusMonitor.state.subscribe(refreshMedia)
  if (room.inApp) startCall(room)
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
  store.set(null)
  endCall()
  media = MEDIA_OFF
  setActiveMeeting(null)
  setQuitGuard(false)
}

/** Nút "Rời phòng" (UC-MEET-05 A3), và lúc đăng xuất giữa họp (UC-AUTH-03 A1). */
export async function leaveRoom(meetingId: string): Promise<void> {
  await meetingsApi.leave(meetingId)
  closeRoom(meetingId)
}
