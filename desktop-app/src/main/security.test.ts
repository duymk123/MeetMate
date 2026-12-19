import { describe, expect, it } from 'vitest'
import {
  devServerSource,
  fileSource,
  isAppOrigin,
  isAppUrl,
  isSafeExternalUrl,
  shouldGrantPermission,
  shouldGrantPermissionCheck,
} from './security'

const dev = devServerSource('http://localhost:5173/')
const packaged = fileSource('file:///C:/Program%20Files/MeetMate/resources/app.asar/out/renderer/index.html')

describe('isAppUrl', () => {
  it('bản dev chỉ nhận đúng origin của dev server', () => {
    expect(isAppUrl('http://localhost:5173/#/teams', dev)).toBe(true)
    expect(isAppUrl('http://localhost:5174/', dev)).toBe(false)
    expect(isAppUrl('https://localhost:5173/', dev)).toBe(false)
    expect(isAppUrl('https://evil.example/', dev)).toBe(false)
  })

  it('bản build chỉ nhận đúng file index.html, bỏ qua hash và query', () => {
    expect(isAppUrl('file:///C:/Program%20Files/MeetMate/resources/app.asar/out/renderer/index.html#/login', packaged)).toBe(true)
    expect(isAppUrl('file:///c:/program files/meetmate/resources/app.asar/out/renderer/index.html?x=1', packaged)).toBe(true)
    expect(isAppUrl('file:///C:/Windows/System32/drivers/etc/hosts', packaged)).toBe(false)
    expect(isAppUrl('file:///C:/Program%20Files/MeetMate/resources/app.asar/out/renderer/other.html', packaged)).toBe(false)
    expect(isAppUrl('http://localhost:5173/', packaged)).toBe(false)
  })

  it('chuỗi không phải URL hoặc mã hóa % sai bị từ chối', () => {
    expect(isAppUrl('not a url', dev)).toBe(false)
    expect(isAppUrl('', packaged)).toBe(false)
    expect(isAppUrl('file:///C:/%E0%A4%A/index.html', packaged)).toBe(false)
  })
})

describe('isAppOrigin', () => {
  it('bản dev so đúng origin dev server', () => {
    expect(isAppOrigin('http://localhost:5173', dev)).toBe(true)
    expect(isAppOrigin('http://localhost:5173/', dev)).toBe(true)
    expect(isAppOrigin('https://evil.example', dev)).toBe(false)
  })

  it('bản build chỉ nhận origin file', () => {
    expect(isAppOrigin('file:///', packaged)).toBe(true)
    expect(isAppOrigin('http://localhost:5173', packaged)).toBe(false)
    expect(isAppOrigin('', packaged)).toBe(false)
  })
})

describe('isSafeExternalUrl', () => {
  it('chỉ mở https bằng trình duyệt hệ thống', () => {
    expect(isSafeExternalUrl('https://meet.google.com/abc')).toBe(true)
    for (const url of ['http://example.com', 'file:///C:/x.exe', 'javascript:alert(1)', 'ms-settings:', 'meetmate://teams', 'x']) {
      expect(isSafeExternalUrl(url)).toBe(false)
    }
  })
})

describe('shouldGrantPermission', () => {
  it('cho media từ nguồn giao diện', () => {
    expect(shouldGrantPermission('media', 'http://localhost:5173/#/meetings/1', dev)).toBe(true)
  })

  it('từ chối media từ nguồn khác', () => {
    expect(shouldGrantPermission('media', 'https://evil.example/', dev)).toBe(false)
  })

  it('cho ghi clipboard từ nguồn giao diện, không cho đọc', () => {
    expect(shouldGrantPermission('clipboard-sanitized-write', 'http://localhost:5173/#/teams/1', dev)).toBe(true)
    expect(shouldGrantPermissionCheck('clipboard-sanitized-write', 'file:///', packaged)).toBe(true)
    expect(shouldGrantPermission('clipboard-sanitized-write', 'https://evil.example/', dev)).toBe(false)
    expect(shouldGrantPermissionCheck('clipboard-sanitized-write', 'https://evil.example', dev)).toBe(false)
  })

  it('từ chối mọi quyền khác media và ghi clipboard', () => {
    for (const permission of ['notifications', 'geolocation', 'clipboard-read', 'openExternal', 'fullscreen']) {
      expect(shouldGrantPermission(permission, 'http://localhost:5173/', dev)).toBe(false)
      expect(shouldGrantPermissionCheck(permission, 'http://localhost:5173', dev)).toBe(false)
    }
  })

  it('display-capture chỉ cấp trong lượt cho phép thu âm hệ thống, từ nguồn giao diện', () => {
    expect(shouldGrantPermission('display-capture', 'http://localhost:5173/#/meetings/1', dev)).toBe(false)
    expect(shouldGrantPermissionCheck('display-capture', 'file:///', packaged)).toBe(false)
    expect(shouldGrantPermission('display-capture', 'http://localhost:5173/#/meetings/1', dev, true)).toBe(true)
    expect(shouldGrantPermissionCheck('display-capture', 'file:///', packaged, true)).toBe(true)
    expect(shouldGrantPermission('display-capture', 'https://evil.example/', dev, true)).toBe(false)
    expect(shouldGrantPermissionCheck('display-capture', 'https://evil.example', dev, true)).toBe(false)
    // Lượt cho phép không mở thêm quyền nào khác.
    expect(shouldGrantPermission('geolocation', 'http://localhost:5173/', dev, true)).toBe(false)
  })

  it('lần hỏi lại quyền media theo origin', () => {
    expect(shouldGrantPermissionCheck('media', 'file:///', packaged)).toBe(true)
    expect(shouldGrantPermissionCheck('media', 'https://evil.example', dev)).toBe(false)
  })
})
