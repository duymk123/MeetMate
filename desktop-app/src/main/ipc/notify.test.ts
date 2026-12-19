import { describe, expect, it, vi } from 'vitest'
import { IPC } from '../../shared/ipc'
import { registerNotifyIpc } from './notify'

type FakeEvent = { trusted: boolean }
type Handler = (event: FakeEvent, ...args: unknown[]) => unknown

const ID = '0d6f2a1c-5b1e-4c2a-9f1e-2b7f6c0d9a11'

function setup() {
  const handlers = new Map<string, Handler>()
  const target = { showNotification: vi.fn(), setUnread: vi.fn(), warn: vi.fn() }
  registerNotifyIpc<FakeEvent>({ handle: (channel, listener) => handlers.set(channel, listener) }, target, (event) => event.trusted)
  const invoke = (channel: string, trusted: boolean, ...args: unknown[]) => {
    const handler = handlers.get(channel)
    if (!handler) throw new Error(`Chưa đăng ký ${channel}`)
    return Promise.resolve().then(() => handler({ trusted }, ...args))
  }
  return { target, invoke, handlers }
}

const notification = { notificationId: ID, title: 'Có việc mới', body: 'Viết báo cáo', deepLink: `meetmate://tasks/${ID}` }

describe('registerNotifyIpc', () => {
  it('đăng ký notify:show và tray:unread', () => {
    expect([...setup().handlers.keys()]).toEqual([IPC.notifyShow, IPC.trayUnread])
  })

  it('từ chối lời gọi từ trang không phải giao diện của app', async () => {
    const { target, invoke } = setup()
    await expect(invoke(IPC.notifyShow, false, notification)).rejects.toThrow()
    await expect(invoke(IPC.trayUnread, false, { count: 1 })).rejects.toThrow()
    expect(target.showNotification).not.toHaveBeenCalled()
    expect(target.setUnread).not.toHaveBeenCalled()
  })

  it('tham số đúng thì chuyển cho main xử lý', async () => {
    const { target, invoke } = setup()
    await invoke(IPC.notifyShow, true, notification)
    await invoke(IPC.notifyShow, true, { title: 'Nhắc', body: '', silent: true })
    await invoke(IPC.trayUnread, true, { count: 4 })
    expect(target.showNotification).toHaveBeenCalledWith(notification)
    expect(target.showNotification).toHaveBeenCalledWith({ title: 'Nhắc', body: '', silent: true })
    expect(target.setUnread).toHaveBeenCalledWith(4)
  })

  it('tham số sai thì bỏ qua, cảnh báo không kèm giá trị', async () => {
    const { target, invoke } = setup()
    await invoke(IPC.notifyShow, true, { ...notification, title: '', secret: 'noi-dung-rieng' })
    await invoke(IPC.notifyShow, true, { ...notification, notificationId: 'khong-phai-uuid' })
    await invoke(IPC.trayUnread, true, { count: -1 })
    await invoke(IPC.trayUnread, true, { count: 1.5 })
    expect(target.showNotification).not.toHaveBeenCalled()
    expect(target.setUnread).not.toHaveBeenCalled()
    expect(target.warn).toHaveBeenCalledTimes(4)
    expect(JSON.stringify(target.warn.mock.calls)).not.toContain('noi-dung-rieng')
  })
})
