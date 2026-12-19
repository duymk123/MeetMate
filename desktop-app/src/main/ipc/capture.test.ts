import { describe, expect, it, vi } from 'vitest'
import { IPC } from '../../shared/ipc'
import { registerCaptureIpc } from './capture'

type FakeEvent = { trusted: boolean }
type Handler = (event: FakeEvent, ...args: unknown[]) => unknown

const MEETING_ID = '0d6f2a1c-5b1e-4c2a-9f1e-2b7f6c0d9a11'

function setup() {
  const handlers = new Map<string, Handler>()
  const target = { allowLoopback: vi.fn(), warn: vi.fn() }
  registerCaptureIpc<FakeEvent>({ handle: (channel, listener) => handlers.set(channel, listener) }, target, (event) => event.trusted)
  const invoke = (trusted: boolean, ...args: unknown[]) => {
    const handler = handlers.get(IPC.captureLoopbackAllow)
    if (!handler) throw new Error('Chưa đăng ký capture:loopback-allow')
    return Promise.resolve().then(() => handler({ trusted }, ...args))
  }
  return { target, invoke }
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
})
