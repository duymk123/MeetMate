import { describe, expect, it } from 'vitest'
import { deepLinkFromArgv } from './deep-link'

const ID = '0d6f2a1c-5b1e-4c2a-9f1e-2b7f6c0d9a11'

describe('deepLinkFromArgv', () => {
  it('lấy link trong argv của instance thứ hai, bỏ qua cờ Chromium', () => {
    const argv = ['C:\\MeetMate\\MeetMate.exe', '--allow-file-access-from-files', `meetmate://meetings/${ID}/minutes`]
    expect(deepLinkFromArgv(argv)).toBe(`/meetings/${ID}/minutes`)
  })

  it('không có link thì undefined, link sai thì null', () => {
    expect(deepLinkFromArgv(['MeetMate.exe', '.'])).toBeUndefined()
    expect(deepLinkFromArgv(['MeetMate.exe', 'meetmate://meetings/khong-phai-uuid'])).toBeNull()
  })
})
