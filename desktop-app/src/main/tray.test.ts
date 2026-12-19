import { describe, expect, it, vi } from 'vitest'
import { trayMenuTemplate, trayTooltip } from './tray'

const actions = () => ({ open: vi.fn(), openNotifications: vi.fn(), logout: vi.fn(), quit: vi.fn() })

describe('khay hệ thống', () => {
  it('tooltip nêu số chưa đọc, quá 99 thì ghi 99+', () => {
    expect(trayTooltip(0)).toBe('MeetMate')
    expect(trayTooltip(3)).toBe('MeetMate: 3 thông báo chưa đọc')
    expect(trayTooltip(250)).toBe('MeetMate: 99+ thông báo chưa đọc')
  })

  it('đang đăng nhập: mở app, thông báo kèm số chưa đọc, đăng xuất, thoát', () => {
    const handlers = actions()
    const menu = trayMenuTemplate({ signedIn: true, unread: 2 }, handlers)
    expect(menu.map((item) => item.label ?? item.type)).toEqual([
      'Mở MeetMate',
      'Thông báo (2)',
      'separator',
      'Đăng xuất',
      'Thoát',
    ])
    menu.find((item) => item.label === 'Đăng xuất')?.click?.({} as never, undefined, {} as never)
    expect(handlers.logout).toHaveBeenCalledTimes(1)
  })

  it('chưa đăng nhập: không có đăng xuất, mục thông báo bị khóa', () => {
    const menu = trayMenuTemplate({ signedIn: false, unread: 0 }, actions())
    expect(menu.map((item) => item.label ?? item.type)).toEqual(['Mở MeetMate', 'Thông báo', 'separator', 'Thoát'])
    expect(menu[1]?.enabled).toBe(false)
  })
})
