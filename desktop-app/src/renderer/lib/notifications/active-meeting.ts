import { createStore } from '@/lib/store'

// Cuộc họp người dùng đang ở trong phòng (UC-NOTI-01 A3). Phòng họp gọi setActiveMeeting(meetingId) khi vào phòng,
// setActiveMeeting(null) khi rời. Trong lúc đó chỉ hiện thông báo Windows của chính cuộc họp này.

export const activeMeeting = createStore<string | null>(null)

export function setActiveMeeting(meetingId: string | null): void {
  activeMeeting.set(meetingId)
}
