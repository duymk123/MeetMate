import { describe, expect, it, vi } from 'vitest'
import { createNotifier, type NotificationLike } from './notifications'

const ID = '0d6f2a1c-5b1e-4c2a-9f1e-2b7f6c0d9a11'

function fakeNotifications() {
  type Options = { title: string; body: string; silent: boolean }
  type Entry = { options: Options; click: () => void; shown: boolean }
  const created: Entry[] = []
  const create = (options: Options): NotificationLike => {
    const entry: Entry = { options, click: () => undefined, shown: false }
    created.push(entry)
    return {
      on: (event, listener) => {
        if (event === 'click') entry.click = listener
      },
      show: () => {
        entry.shown = true
      },
    }
  }
  return { created, create }
}

describe('thông báo Windows', () => {
  it('hiện tiêu đề, nội dung; bấm thì mở đường dẫn của link kèm id thông báo', () => {
    const { created, create } = fakeNotifications()
    const onClick = vi.fn()
    createNotifier({ create, isSupported: () => true, onClick }).show({
      notificationId: ID,
      title: 'Biên bản đã phát hành',
      body: 'Họp tuần',
      deepLink: `meetmate://meetings/${ID}/minutes`,
    })
    expect(created[0]?.options).toEqual({ title: 'Biên bản đã phát hành', body: 'Họp tuần', silent: false })
    expect(created[0]?.shown).toBe(true)
    created[0]?.click()
    expect(onClick).toHaveBeenCalledWith({ path: `/meetings/${ID}/minutes`, notificationId: ID })
  })

  it('link sai thì bấm mở SCR-18', () => {
    const { created, create } = fakeNotifications()
    const onClick = vi.fn()
    createNotifier({ create, isSupported: () => true, onClick }).show({
      title: 'T',
      body: '',
      deepLink: 'https://example.com',
    })
    created[0]?.click()
    expect(onClick).toHaveBeenCalledWith({ path: '/notifications' })
  })

  it('không có link thì bấm chỉ mở cửa sổ; silent thì không phát chuông', () => {
    const { created, create } = fakeNotifications()
    const onClick = vi.fn()
    createNotifier({ create, isSupported: () => true, onClick }).show({ title: 'T', body: '', silent: true })
    expect(created[0]?.options.silent).toBe(true)
    created[0]?.click()
    expect(onClick).toHaveBeenCalledWith(null)
  })

  it('máy không hỗ trợ thông báo thì không làm gì', () => {
    const { created, create } = fakeNotifications()
    createNotifier({ create, isSupported: () => false, onClick: vi.fn() }).show({
      title: 'T',
      body: '',
      deepLink: 'meetmate://teams',
    })
    expect(created).toHaveLength(0)
  })
})
