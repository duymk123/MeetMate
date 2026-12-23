import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { ApiError } from '@/lib/api/errors'
import type { RoomMedia } from '@/lib/api/meetings'
import type { FocusMonitorState } from '@/lib/focus/monitor'
import type { CallState } from '@/lib/call/call'
import type { LiveMicOptions } from '@/lib/live/microphone'
import type { Store } from '@/lib/store'

const mocks = vi.hoisted(() => ({
  heartbeat: vi.fn<(id: string, media: RoomMedia) => Promise<void>>(async () => undefined),
  focus: { state: null as unknown as Store<Partial<FocusMonitorState>> },
  call: { state: null as unknown as Store<Partial<CallState>>, join: vi.fn(), leave: vi.fn(), retry: vi.fn() },
  mic: { options: null as LiveMicOptions | null, start: vi.fn(), setMuted: vi.fn(), dispose: vi.fn() },
}))
const CALL_OFF: Partial<CallState> = { micOn: true, micSending: false, cameraOn: false, ended: null, errorCode: null }
vi.mock('@/lib/call/call', async () => {
  const { createStore } = await import('@/lib/store')
  mocks.call.state = createStore<Partial<CallState>>({})
  return { call: mocks.call }
})
vi.mock('@/lib/live/microphone', () => ({
  MIC_IDLE: { sending: false, muted: false, paused: false, busy: false, notice: '' },
  createLiveMic: (options: LiveMicOptions) => {
    mocks.mic.options = options
    return mocks.mic
  },
}))
vi.mock('@/lib/api/meetings', () => ({ meetingsApi: { heartbeat: mocks.heartbeat, leave: async () => undefined } }))
vi.mock('@/lib/focus/monitor', async () => {
  const { createStore } = await import('@/lib/store')
  mocks.focus.state = createStore<Partial<FocusMonitorState>>({ meetingId: null, camera: false, cameraStream: null })
  return { focusMonitor: mocks.focus }
})
const { closeRoom, currentRoom, lostRoom, openRoom, resumeRecording, setRoomMic } = await import('@/lib/meeting/room')

const ROOM = { meetingId: 'm1', title: 'Họp', live: true }
const sent = () => mocks.heartbeat.mock.calls.map(([, media]) => [media.micOn, media.cameraOn])

beforeEach(() => {
  vi.useFakeTimers()
  vi.clearAllMocks()
  mocks.call.state.set(CALL_OFF)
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
  expect(lostRoom.get()).toBe('m1')
  openRoom(ROOM)
  expect(lostRoom.get()).toBeNull()
  // Tự rời phòng thì không phải là bị mất phòng.
  closeRoom()
  expect(lostRoom.get()).toBeNull()
})

describe('họp trong MeetMate', () => {
  const change = (changes: Partial<CallState>) => mocks.call.state.set({ ...mocks.call.state.get(), ...changes })
  const record = (sending: boolean) => mocks.mic.options!.state.set({ ...mocks.mic.options!.state.get(), sending })

  it('vào phòng thì vào cuộc gọi và ghi; báo mic, camera của cuộc gọi, không báo camera giám sát', async () => {
    openRoom({ ...ROOM, inApp: true })
    await vi.advanceTimersByTimeAsync(0)
    expect(mocks.call.join).toHaveBeenCalledExactlyOnceWith('m1')
    expect(mocks.mic.options).toMatchObject({ meetingId: 'm1', keepAlive: true })
    expect(mocks.mic.start).toHaveBeenCalledOnce()
    mocks.focus.state.set({ meetingId: 'm1', camera: true, cameraStream: {} as MediaStream })
    change({ micSending: true })
    change({ cameraOn: true })
    change({ micOn: false })
    expect(mocks.mic.setMuted).toHaveBeenLastCalledWith(true)
    change({ micOn: true, micSending: false })
    expect(mocks.mic.setMuted).toHaveBeenLastCalledWith(false)
    // Cuộc gọi hỏng nhưng phiên âm vẫn thu giọng thì mic vẫn là bật.
    record(true)
    await vi.advanceTimersByTimeAsync(0)
    expect(sent()[0]).toEqual([false, false])
    expect(sent().at(-1)).toEqual([true, true])
    closeRoom()
    expect(mocks.call.leave).toHaveBeenCalledOnce()
    expect(mocks.mic.dispose).toHaveBeenCalledOnce()
    change({ cameraOn: false })
    expect(currentRoom.get()).toBeNull()
  })

  it('chưa bắt đầu thì gọi nhưng chưa ghi; đồng ý lại điều khoản thì ghi và gọi tiếp', () => {
    openRoom({ ...ROOM, live: false, inApp: true })
    expect(mocks.call.join).toHaveBeenCalledOnce()
    expect(mocks.mic.start).not.toHaveBeenCalled()
    change({ errorCode: 'CONSENT_REQUIRED' })
    resumeRecording()
    expect(mocks.mic.start).toHaveBeenCalledOnce()
    expect(mocks.call.retry).toHaveBeenCalledOnce()
  })

  it('bị đưa ra khỏi cuộc gọi thì hỏi server ngay, không còn trong phòng thì đóng phòng', async () => {
    openRoom({ ...ROOM, inApp: true })
    await vi.advanceTimersByTimeAsync(0)
    mocks.heartbeat.mockRejectedValueOnce(new ApiError({ code: 'NOT_FOUND', status: 404 }))
    change({ ended: 'removed' })
    await vi.advanceTimersByTimeAsync(0)
    expect(currentRoom.get()).toBeNull()
    expect(mocks.call.leave).toHaveBeenCalledOnce()
  })

  it('chủ trì đổi nơi họp trước giờ thì vào hoặc ra khỏi cuộc gọi, vẫn ở trong phòng', () => {
    openRoom({ ...ROOM, live: false, inApp: true })
    openRoom({ ...ROOM, live: false, inApp: false })
    expect(mocks.call.leave).toHaveBeenCalledOnce()
    expect(currentRoom.get()).toMatchObject({ meetingId: 'm1', inApp: false })
    openRoom({ ...ROOM, live: false, inApp: true })
    expect(mocks.call.join).toHaveBeenCalledTimes(2)
  })
})
