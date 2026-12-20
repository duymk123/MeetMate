import { describe, expect, it } from 'vitest'
import { loadForegroundReader } from './foreground-window'

// Chạy với Win32 API thật, nên chỉ trên Windows. Máy CI có thể không có cửa sổ nào được chọn.
describe.runIf(process.platform === 'win32')('loadForegroundReader', () => {
  it('đọc cửa sổ đang mở mà không lỗi, chỉ lấy tên file của tiến trình', async () => {
    const read = await loadForegroundReader(process.pid)
    for (let i = 0; i < 20; i++) {
      const window = read()
      if (!window) continue
      expect(window.own).toBe(false)
      expect(window.processName ?? '').not.toMatch(/[\\/]/)
      expect(window.title).not.toContain('\0')
    }
  })
})
