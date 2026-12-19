import { describe, expect, it, vi } from 'vitest'
import { createLinkRelay } from './link-relay'

describe('createLinkRelay', () => {
  it('giữ link đến trước khi trang tải xong, gửi một lần khi tải xong', () => {
    const send = vi.fn()
    const relay = createLinkRelay(send)
    relay.open({ path: '/teams' })
    expect(send).not.toHaveBeenCalled()

    relay.pageLoaded()
    relay.pageLoaded()
    expect(send).toHaveBeenCalledTimes(1)
    expect(send).toHaveBeenCalledWith({ path: '/teams' })
  })

  it('trang đã tải thì gửi ngay, mỗi link một lần', () => {
    const send = vi.fn()
    const relay = createLinkRelay(send)
    relay.pageLoaded()
    relay.open({ path: '/notifications' })
    relay.open({ path: '/focus/me', notificationId: '2b6f6a3e-8d1c-4a8e-9f3b-6c2d1e0a9b7c' })
    expect(send.mock.calls).toEqual([
      [{ path: '/notifications' }],
      [{ path: '/focus/me', notificationId: '2b6f6a3e-8d1c-4a8e-9f3b-6c2d1e0a9b7c' }],
    ])
  })

  it('trang mất (tải lại, renderer chết) thì giữ link tới lần tải sau, chỉ giữ link mới nhất', () => {
    const send = vi.fn()
    const relay = createLinkRelay(send)
    relay.pageLoaded()
    relay.pageGone()
    relay.open({ path: '/teams' })
    relay.open({ path: '/notifications' })
    expect(send).not.toHaveBeenCalled()

    relay.pageLoaded()
    expect(send.mock.calls).toEqual([[{ path: '/notifications' }]])
  })
})
