// Phân loại cửa sổ đang mở theo danh mục ứng dụng và ngoại lệ của cuộc họp (mục "S1" của focus-engine.md). Tiêu đề cửa
// sổ và tên tiến trình chỉ đi tới đây: kết quả chỉ có loại và khóa mục danh mục (FE-1, BR-FOCUS-01).

import type { AppCatalogParams, ForegroundSample } from '../../shared/ipc'

export interface ForegroundWindow {
  /** Cửa sổ của chính MeetMate. */
  own: boolean
  /** Tên file của tiến trình, ví dụ "chrome.exe". `null` khi Windows không cho đọc. */
  processName: string | null
  title: string
}

/** Đọc cửa sổ đang mở. `null` khi không có cửa sổ nào được chọn. Ném lỗi khi không đọc được. */
export type ForegroundReader = () => ForegroundWindow | null

export type Classification = Omit<ForegroundSample, 'at'>
export type AppClassifier = (window: ForegroundWindow | null) => Classification

type CatalogItem = AppCatalogParams['items'][number]

/** Không đọc được cửa sổ: S1 không chạy (UC-FOCUS-02 E2). */
export const UNKNOWN_APP: Classification = { kind: 'UNKNOWN', category: null, itemKey: null, matchedBy: null }
/** Không có trong danh mục, không có cửa sổ, màn hình khóa: không tạo S1 (FE-4). */
export const UNLISTED_APP: Classification = { kind: 'UNLISTED', category: null, itemKey: null, matchedBy: null }
const OWN_APP: Classification = { kind: 'MEETING', category: 'MEETING', itemKey: null, matchedBy: null }

/** Bỏ khác biệt hoa thường và cách gõ dấu tiếng Việt (dựng sẵn hay tổ hợp). */
const normalize = (text: string): string => text.normalize('NFC').toLowerCase()

export function createAppClassifier(
  items: AppCatalogParams['items'],
  appExceptions: readonly string[],
): AppClassifier {
  const exceptions = new Set(appExceptions)
  const byProcess = new Map<string, CatalogItem>()
  const byKeyword: { keyword: string; item: CatalogItem }[] = []
  for (const item of items) {
    for (const name of item.processNames) {
      const key = normalize(name.trim())
      if (key && !byProcess.has(key)) byProcess.set(key, item)
    }
    for (const raw of item.windowTitleKeywords) {
      // Không cắt khoảng trắng: "Meet -" là chuỗi có chủ ý.
      const keyword = normalize(raw)
      if (keyword.trim()) byKeyword.push({ keyword, item })
    }
  }
  // Chuỗi dài nhất thắng: lấy mục đầu tiên khớp.
  byKeyword.sort((a, b) => b.keyword.length - a.keyword.length)

  const result = (item: CatalogItem, matchedBy: 'PROCESS' | 'TITLE'): Classification => ({
    kind:
      item.category === 'MEETING'
        ? 'MEETING'
        : item.category === 'WORK' || exceptions.has(item.itemKey)
          ? 'ALLOWED'
          : 'RESTRICTED',
    category: item.category,
    itemKey: item.itemKey,
    matchedBy,
  })

  return (window) => {
    if (!window) return UNLISTED_APP
    if (window.own) return OWN_APP
    // Không biết tên tiến trình thì không xét tiêu đề: tài liệu Word tên "Kế hoạch YouTube" sẽ bị nhận nhầm.
    if (window.processName === null) return UNKNOWN_APP
    const app = byProcess.get(normalize(window.processName))
    if (app) return result(app, 'PROCESS')
    const title = normalize(window.title)
    const page = byKeyword.find(({ keyword }) => title.includes(keyword))
    return page ? result(page.item, 'TITLE') : UNLISTED_APP
  }
}
