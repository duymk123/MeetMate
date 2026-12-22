import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { ApiError } from '@/lib/api/errors'
import type { RoomMedia } from '@/lib/api/meetings'
import type { FocusMonitorState } from '@/lib/focus/monitor'
import type { Store } from '@/lib/store'

const mocks = vi.hoisted(() => ({
  heartbeat: vi.fn<(id: string, media: RoomMedia) => Promise<void>>(async () => undefined),
  focus: { state: null as unknown as Store<Partial<FocusMonitorState>> },
}))
vi.mock('@/lib/api/meetings', () => ({ meetingsApi: { heartbeat: mocks.heartbeat, leave: async () => undefined } }))
vi.mock('@/lib/focus/monitor', async () => {
  const { createStore } = await import('@/lib/store')
  mocks.focus.state = createStore<Partial<FocusMonitorState>>({ meetingId: null, camera: false, cameraStream: null })
  return { focusMonitor: mocks.focus }
})
const { closeRoom, currentRoom, openRoom, setRoomMic } = await import('@/lib/meeting/room')

const ROOM = { meetingId: 'm1', title: 'Họp', live: true }
const sent = () => mocks.heartbeat.mock.calls.map(([, media]) => [media.micOn, media.cameraOn])

beforeEach(() => {
  vi.useFakeTimers()
  mocks.heartbeat.mockClear()
})
afterEach(() => {
  closeRoom()
  setRoomMic('m1', false)
  mocks.focus.state.set({ meetingId: null, camera: false, cameraStream: null })
  vi.useRealTimers()
})

it('bật, tắt mic hoặc camera thì báo server ngay; nhịp 30 giây gửi lại cùng trạng thái', async () => {
  openRoom(ROOM)
  await vi.advanceTimersByTimeAsync(0)
  setRoomMic('m1', true)
  await vi.advanceTimersByTimeAsync(0)
  setRoomMic('m1', true)
  mocks.focus.state.set({ meetingId: 'm1', camera: true, cameraStream: {} as MediaStream })
  await vi.advanceTimersByTimeAsync(0)
  setRoomMic('m1', false)
  await vi.advanceTimersByTimeAsync(0)
  expect(sent()).toEqual([[false, false], [true, false], [true, true], [false, true]])
  await vi.advanceTimersByTimeAsync(30_000)
  expect(sent()).toHaveLength(5)
  expect(sent().at(-1)).toEqual([false, true])
})

it('đổi liên tục lúc lần gửi trước chưa xong: gửi lần lượt, lần cuối là trạng thái mới nhất', async () => {
  openRoom(ROOM)
  await vi.advanceTimersByTimeAsync(0)
  let release = (): void => undefined
  mocks.heartbeat.mockImplementationOnce(() => new Promise((resolve) => { release = resolve }))
  setRoomMic('m1', true)
  setRoomMic('m1', false)
  setRoomMic('m1', true)
  setRoomMic('m1', false)
  expect(sent()).toEqual([[false, false], [true, false]])
  release()
  await vi.advanceTimersByTimeAsync(0)
  expect(sent()).toEqual([[false, false], [true, false], [false, false]])
})

it('mic của phòng khác không tính; server nói không còn trong phòng thì đóng phòng', async () => {
  setRoomMic('m2', true)
  openRoom(ROOM)
  await vi.advanceTimersByTimeAsync(0)
  expect(sent()).toEqual([[false, false]])
  mocks.heartbeat.mockRejectedValueOnce(new ApiError({ code: 'INVALID_STATE', status: 409 }))
  await vi.advanceTimersByTimeAsync(30_000)
  expect(currentRoom.get()).toBeNull()
})
