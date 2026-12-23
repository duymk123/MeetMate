import { describe, expect, it } from 'vitest'
import {
  devServerSource,
  fileSource,
  isAllowedRequest,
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

describe('isAllowedRequest', () => {
  const backend = ['https://api.meetmate.vn', 'wss://api.meetmate.vn', 'https://files.meetmate.vn']
  const APP = 'file:///C:/Program%20Files/MeetMate/resources/app.asar/out/renderer'

  it('cho Gateway, WebSocket và MinIO, chặn mọi địa chỉ khác', () => {
    for (const source of [dev, packaged]) {
      expect(isAllowedRequest('https://api.meetmate.vn/api/v1/teams?page=0', source, backend)).toBe(true)
      expect(isAllowedRequest('wss://api.meetmate.vn/ws/realtime', source, backend)).toBe(true)
      expect(isAllowedRequest('https://files.meetmate.vn/avatars/a.png?X-Amz-Signature=x', source, backend)).toBe(true)
      for (const url of [
        'https://odml.pa.googleapis.com/v1/log',
        'http://api.meetmate.vn/api/v1/teams',
        'https://api.meetmate.vn.evil.example/',
        'https://api.meetmate.vn:8443/',
        'ftp://files.meetmate.vn/a',
        'không phải url',
      ]) {
        expect(isAllowedRequest(url, source, backend)).toBe(false)
      }
    }
  })

  it('cho LiveKit Cloud của cuộc gọi, chặn tên miền giả và kết nối không mã hóa', () => {
    for (const url of ['wss://meetmate-abc.livekit.cloud/rtc?access_token=x', 'https://meetmate-abc.osingapore1b.production.livekit.cloud/settings/regions']) {
      expect(isAllowedRequest(url, packaged, backend)).toBe(true)
    }
    for (const url of [
      'ws://meetmate-abc.livekit.cloud/rtc',
      'https://livekit.cloud.evil.example/',
      'https://evillivekit.cloud/',
      'https://meetmate-abc.livekit.cloud:8443/',
    ]) {
      expect(isAllowedRequest(url, packaged, backend)).toBe(false)
    }
  })

  it('bản build chỉ đọc file trong thư mục giao diện', () => {
    expect(isAllowedRequest(`${APP}/index.html`, packaged, backend)).toBe(true)
    expect(isAllowedRequest(`${APP}/assets/face_landmarker-abc.task`, packaged, backend)).toBe(true)
    expect(isAllowedRequest('file:///c:/program files/meetmate/resources/app.asar/out/renderer/assets/a.js', packaged, backend)).toBe(true)
    for (const url of [
      'file:///C:/Users/ha/Documents/luong.xlsx',
      `${APP}/../main/index.js`,
      `${APP}/assets/..%5c..%5cmain%5cindex.js`,
      `${APP}/%2e%2e%2fmain/index.js`,
      `${APP}-khac/a.js`,
      `${APP}/index.html`.replace('file:', 'x:'),
      'http://localhost:5173/',
    ]) {
      expect(isAllowedRequest(url, packaged, backend)).toBe(false)
    }
  })

  it('bản dev cho dev server và HMR, không cho đọc file', () => {
    expect(isAllowedRequest('http://localhost:5173/src/main.tsx', dev, backend)).toBe(true)
    expect(isAllowedRequest('ws://localhost:5173/?token=x', dev, backend)).toBe(true)
    expect(isAllowedRequest('file:///C:/Users/ha/a.txt', dev, backend)).toBe(false)
  })

  it('cho dữ liệu trong bộ nhớ của trang', () => {
    expect(isAllowedRequest('blob:null/4a1c', packaged, backend)).toBe(true)
    expect(isAllowedRequest('data:image/png;base64,AA==', packaged, backend)).toBe(true)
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

  it('display-capture chỉ cấp trong lượt cho phép thu âm hệ thống hoặc chia sẻ màn hình, từ nguồn giao diện', () => {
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
