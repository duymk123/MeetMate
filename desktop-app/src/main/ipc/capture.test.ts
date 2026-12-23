import { describe, expect, it, vi } from 'vitest'
import { IPC } from '../../shared/ipc'
import { registerCaptureIpc } from './capture'

type FakeEvent = { trusted: boolean }
type Handler = (event: FakeEvent, ...args: unknown[]) => unknown

const MEETING_ID = '0d6f2a1c-5b1e-4c2a-9f1e-2b7f6c0d9a11'

function setup() {
  const handlers = new Map<string, Handler>()
  const screens = [{ screenId: '11', width: 1920, height: 1080, primary: true }]
  const target = { allowLoopback: vi.fn(), allowScreen: vi.fn(), screens: vi.fn(() => screens), warn: vi.fn() }
  registerCaptureIpc<FakeEvent>({ handle: (channel, listener) => handlers.set(channel, listener) }, target, (event) => event.trusted)
  const call = (channel: string, trusted: boolean, ...args: unknown[]) => {
    const handler = handlers.get(channel)
    if (!handler) throw new Error('Chưa đăng ký ' + channel)
    return Promise.resolve().then(() => handler({ trusted }, ...args))
  }
  const invoke = (trusted: boolean, ...args: unknown[]) => call(IPC.captureLoopbackAllow, trusted, ...args)
  return { target, invoke, call, screens }
}

describe('registerCaptureIpc', () => {
  it('tham số đúng thì mở lượt cho phép', async () => {
    const { target, invoke } = setup()
    await invoke(true, { meetingId: MEETING_ID })
    expect(target.allowLoopback).toHaveBeenCalledTimes(1)
  })

  it('từ chối lời gọi từ trang không phải giao diện của app', async () => {
    const { target, invoke } = setup()
    await expect(invoke(false, { meetingId: MEETING_ID })).rejects.toThrow()
    expect(target.allowLoopback).not.toHaveBeenCalled()
  })

  it('tham số sai thì không mở lượt, cảnh báo không kèm giá trị', async () => {
    const { target, invoke } = setup()
    await invoke(true, { meetingId: 'không-phải-uuid' })
    await invoke(true, { meetingId: MEETING_ID, extra: 1 })
    await invoke(true)
    expect(target.allowLoopback).not.toHaveBeenCalled()
    expect(target.warn).toHaveBeenCalledTimes(3)
    expect(target.warn.mock.calls.flat().join(' ')).not.toContain('không-phải-uuid')
  })

  it('chia sẻ màn hình: liệt kê, mở lượt cho đúng màn hình đã chọn, chặn nguồn lạ và tham số sai', async () => {
    const { target, call, screens } = setup()
    await expect(call(IPC.captureScreens, true)).resolves.toEqual(screens)
    await call(IPC.captureScreenAllow, true, { meetingId: MEETING_ID, screenId: '11' })
    expect(target.allowScreen).toHaveBeenCalledExactlyOnceWith('11')
    for (const screenId of ['window:12:0', '', 11]) await call(IPC.captureScreenAllow, true, { meetingId: MEETING_ID, screenId })
    expect(target.warn).toHaveBeenCalledTimes(3)
    await expect(call(IPC.captureScreens, false)).rejects.toThrow()
    await expect(call(IPC.captureScreenAllow, false, { meetingId: MEETING_ID, screenId: '11' })).rejects.toThrow()
    expect(target.allowScreen).toHaveBeenCalledTimes(1)
    expect(target.allowLoopback).not.toHaveBeenCalled()
  })
})
