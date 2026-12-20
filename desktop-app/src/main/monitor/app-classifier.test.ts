import { describe, expect, it } from 'vitest'
import type { AppCatalogParams } from '../../shared/ipc'
import { createAppClassifier, type ForegroundWindow } from './app-classifier'

const item = (
  itemKey: string,
  category: AppCatalogParams['items'][number]['category'],
  processNames: string[],
  windowTitleKeywords: string[] = [],
) => ({ itemKey, category, processNames, windowTitleKeywords })

const CATALOG = [
  item('zoom', 'MEETING', ['Zoom.exe']),
  item('google-meet', 'MEETING', [], ['Google Meet', 'Meet -']),
  item('ms-word', 'WORK', ['WINWORD.EXE']),
  item('google-docs', 'WORK', [], ['Google Docs']),
  item('youtube', 'VIDEO', [], ['YouTube']),
  item('zalo', 'SOCIAL', ['Zalo.exe']),
  item('phim', 'VIDEO', [], ['Xem phim trực tuyến']),
  item('rong', 'GAME', [''], ['', ' ']),
]
const window = (processName: string | null, title = ''): ForegroundWindow => ({ own: false, processName, title })
const classify = (target: ForegroundWindow | null, exceptions: string[] = []) =>
  createAppClassifier(CATALOG, exceptions)(target)

describe('createAppClassifier', () => {
  it('nhận theo tên tiến trình không phân biệt hoa thường, đứng trước tiêu đề', () => {
    expect(classify(window('zoom.EXE'))).toEqual({
      kind: 'MEETING', category: 'MEETING', itemKey: 'zoom', matchedBy: 'PROCESS',
    })
    // Tài liệu Word tên "Kế hoạch YouTube" vẫn là Word.
    expect(classify(window('WINWORD.EXE', 'Kế hoạch YouTube - Word'))).toEqual({
      kind: 'ALLOWED', category: 'WORK', itemKey: 'ms-word', matchedBy: 'PROCESS',
    })
  })

  it('trang web nhận theo tiêu đề tab, chuỗi dài nhất thắng', () => {
    expect(classify(window('chrome.exe', 'Nhạc - YouTube - Google Chrome'))).toEqual({
      kind: 'RESTRICTED', category: 'VIDEO', itemKey: 'youtube', matchedBy: 'TITLE',
    })
    expect(classify(window('chrome.exe', 'Cách dùng Google Meet - YouTube'))).toMatchObject({
      kind: 'MEETING', itemKey: 'google-meet',
    })
    expect(classify(window('msedge.exe', 'Ghi chú - Google Docs'))).toMatchObject({ kind: 'ALLOWED' })
    expect(classify(window('msedge.exe', 'Kịch bản kênh YouTube - Google Docs'))).toMatchObject({ kind: 'ALLOWED' })
    // Dấu tiếng Việt tổ hợp hay dựng sẵn đều khớp.
    expect(classify(window('chrome.exe', 'XEM PHIM TRỰC TUYẾN'.normalize('NFD')))).toMatchObject({ itemKey: 'phim' })
  })

  it('ngoại lệ của nhóm không tạo S1 (BR-FOCUS-06)', () => {
    expect(classify(window('Zalo.exe'))).toMatchObject({ kind: 'RESTRICTED', category: 'SOCIAL' })
    expect(classify(window('Zalo.exe'), ['zalo'])).toMatchObject({ kind: 'ALLOWED', itemKey: 'zalo' })
  })

  it('cửa sổ của MeetMate là ứng dụng họp; không có cửa sổ hay ngoài danh mục là UNLISTED', () => {
    expect(classify({ own: true, processName: null, title: '' })).toMatchObject({ kind: 'MEETING' })
    expect(classify(null)).toMatchObject({ kind: 'UNLISTED', itemKey: null })
    // Chuỗi trống trong danh mục không khớp mọi cửa sổ.
    expect(classify(window('notepad.exe', 'ghi chú'))).toMatchObject({ kind: 'UNLISTED' })
  })

  it('không đọc được tên tiến trình thì UNKNOWN, không đoán theo tiêu đề', () => {
    expect(classify(window(null, 'Kế hoạch YouTube'))).toEqual({
      kind: 'UNKNOWN', category: null, itemKey: null, matchedBy: null,
    })
  })
})
