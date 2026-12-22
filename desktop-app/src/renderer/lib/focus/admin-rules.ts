import type { CatalogItemBody, LevelThresholds } from '@/lib/api/admin-focus'
import type { AppCategory, CatalogItem, FocusLevel, SignalType } from '@/lib/api/focus'

// Luật kiểm trên máy của tab "Giám sát" ở SCR-19 (UC-ADM-03), cùng luật với focus-service để admin thấy lỗi ngay
// tại ô đang sửa. Server vẫn kiểm lại; lỗi của server hiện ở cùng ô theo `field` của fieldErrors.

export const FOCUS_LEVELS: FocusLevel[] = ['LIGHT', 'MEDIUM', 'STRICT']
export const SIGNALS: SignalType[] = ['S1_OFF_MEETING_APP', 'S2_ABSENT', 'S3_NOT_LOOKING', 'S4_IDLE_SILENT']
export const CATEGORIES: AppCategory[] = ['MEETING', 'WORK', 'SOCIAL', 'VIDEO', 'GAME', 'OTHER']
export const LEVEL_LABELS: Record<FocusLevel, string> = { LIGHT: 'Nhẹ', MEDIUM: 'Vừa', STRICT: 'Chặt' }

export const THRESHOLD_MIN = 10
export const THRESHOLD_MAX = 1800
/** Ngưỡng nhỏ nhất của một ô. S2, S3 được cảnh báo cùng lúc với nhắc nên "cảnh báo thêm" được để 0 (V14). */
export const thresholdMin = (signal: SignalType, field: ThresholdField): number =>
  field === 'warnAfterSeconds' && (signal === 'S2_ABSENT' || signal === 'S3_NOT_LOOKING') ? 0 : THRESHOLD_MIN
const MAX_IDENTIFIERS = 20
const MAX_TEXT = 100
export const ITEM_KEY_PATTERN = /^[a-z0-9-]{2,50}$/

export type ThresholdField = 'nudgeAfterSeconds' | 'warnAfterSeconds'
/** Chuỗi đang gõ trong từng ô, chưa đổi sang số. */
export type ThresholdDraft = Record<FocusLevel, Record<SignalType, Record<ThresholdField, string>>>

/** Trùng `field` trong fieldErrors của server, ví dụ `levels.STRICT.S1_OFF_MEETING_APP.nudgeAfterSeconds`. */
export const thresholdPath = (level: FocusLevel, signal: SignalType, field: ThresholdField) =>
  `levels.${level}.${signal}.${field}`

/** Mỗi cặp: mức ngắn hơn, mức dài hơn. */
const ORDER: [FocusLevel, FocusLevel][] = [['STRICT', 'MEDIUM'], ['MEDIUM', 'LIGHT']]

export function toThresholdDraft(levels: LevelThresholds): ThresholdDraft {
  const draft = {} as ThresholdDraft
  for (const level of FOCUS_LEVELS) {
    draft[level] = {} as ThresholdDraft[FocusLevel]
    for (const signal of SIGNALS) {
      const threshold = levels[level]?.[signal]
      draft[level][signal] = {
        nudgeAfterSeconds: threshold ? String(threshold.nudgeAfterSeconds) : '',
        warnAfterSeconds: threshold ? String(threshold.warnAfterSeconds) : '',
      }
    }
  }
  return draft
}

/** Số nguyên trong khoảng cho phép; chuỗi khác trả null. */
export function parseSeconds(text: string, min = THRESHOLD_MIN): number | null {
  if (!/^\d{1,4}$/.test(text.trim())) return null
  const value = Number(text.trim())
  return value >= min && value <= THRESHOLD_MAX ? value : null
}

/** null khi còn ô sai. */
export function fromThresholdDraft(draft: ThresholdDraft): LevelThresholds | null {
  if (Object.keys(thresholdErrors(draft)).length > 0) return null
  const levels = {} as LevelThresholds
  for (const level of FOCUS_LEVELS) {
    levels[level] = {} as LevelThresholds[FocusLevel]
    for (const signal of SIGNALS) {
      levels[level][signal] = {
        nudgeAfterSeconds: Number(draft[level][signal].nudgeAfterSeconds.trim()),
        warnAfterSeconds: Number(draft[level][signal].warnAfterSeconds.trim()),
      }
    }
  }
  return levels
}

/** Lỗi theo đường dẫn ô. Với mỗi tín hiệu, từng ngưỡng của mức Chặt không lớn hơn mức Vừa, mức Vừa không lớn hơn mức Nhẹ. */
export function thresholdErrors(draft: ThresholdDraft): Record<string, string> {
  const errors: Record<string, string> = {}
  for (const level of FOCUS_LEVELS) {
    for (const signal of SIGNALS) {
      for (const field of ['nudgeAfterSeconds', 'warnAfterSeconds'] as const) {
        const min = thresholdMin(signal, field)
        if (parseSeconds(draft[level][signal][field], min) === null) {
          errors[thresholdPath(level, signal, field)] = `Nhập số giây từ ${min} đến ${THRESHOLD_MAX}.`
        }
      }
    }
  }
  for (const [shorter, longer] of ORDER) {
    for (const signal of SIGNALS) {
      for (const field of ['nudgeAfterSeconds', 'warnAfterSeconds'] as const) {
        const a = parseSeconds(draft[shorter][signal][field], thresholdMin(signal, field))
        const b = parseSeconds(draft[longer][signal][field], thresholdMin(signal, field))
        if (a !== null && b !== null && a > b) {
          const what = field === 'nudgeAfterSeconds' ? 'Nhắc sau' : 'Cảnh báo thêm'
          errors[thresholdPath(shorter, signal, field)] =
            `${what} của mức ${LEVEL_LABELS[shorter]} không được dài hơn mức ${LEVEL_LABELS[longer]} (${b} giây).`
        }
      }
    }
  }
  return errors
}

export function sameThresholds(draft: ThresholdDraft, levels: LevelThresholds): boolean {
  return FOCUS_LEVELS.every(level => SIGNALS.every(signal =>
    draft[level][signal].nudgeAfterSeconds.trim() === String(levels[level]?.[signal]?.nudgeAfterSeconds)
    && draft[level][signal].warnAfterSeconds.trim() === String(levels[level]?.[signal]?.warnAfterSeconds)))
}

export type CatalogDraft = {
  itemKey: string
  displayName: string
  category: AppCategory | ''
  /** Mỗi dòng một tên. */
  processNames: string
  windowTitleKeywords: string
}

export type CatalogField = keyof CatalogDraft

/** Cùng cách so của bộ phân loại trên máy (app-classifier.ts). */
const processKey = (value: string) => value.trim().toLowerCase()
const keywordKey = (value: string) => value.normalize('NFC').toLowerCase()

/** Dòng không rỗng, bỏ khoảng trắng hai đầu và bỏ dòng lặp. */
function lines(text: string, key: (value: string) => string): string[] {
  const seen = new Set<string>()
  const result: string[] = []
  for (const line of text.split('\n')) {
    const value = line.trim()
    if (value && !seen.has(key(value))) {
      seen.add(key(value))
      result.push(value)
    }
  }
  return result
}

export function toCatalogDraft(item: CatalogItem): CatalogDraft {
  return {
    itemKey: item.itemKey,
    displayName: item.displayName,
    category: item.category,
    processNames: item.processNames.join('\n'),
    windowTitleKeywords: item.windowTitleKeywords.join('\n'),
  }
}

function identifierErrors(values: string[], noun: string, key: (value: string) => string, others: CatalogItem[],
                          pick: (item: CatalogItem) => string[]): string | null {
  if (values.length > MAX_IDENTIFIERS) return `Tối đa ${MAX_IDENTIFIERS} ${noun}.`
  if (values.some(value => value.length > MAX_TEXT)) return `Mỗi dòng tối đa ${MAX_TEXT} ký tự.`
  for (const value of values) {
    const owner = others.find(item => pick(item).some(other => key(other) === key(value)))
    if (owner) return `“${value}” đã có ở mục ${owner.displayName}.`
  }
  return null
}

/**
 * Kiểm một mục trước khi gửi. `editing` là khóa của mục đang sửa, null khi thêm mới. Một tên tiến trình hay từ khóa
 * chỉ thuộc một mục, để kết quả phân loại trên máy không tùy thứ tự các mục.
 */
export function checkCatalogItem(draft: CatalogDraft, items: CatalogItem[], editing: string | null):
  { errors: Partial<Record<CatalogField, string>>; body: CatalogItemBody | null } {
  const errors: Partial<Record<CatalogField, string>> = {}
  const itemKey = editing ?? draft.itemKey.trim()
  if (editing === null) {
    if (!ITEM_KEY_PATTERN.test(itemKey)) {
      errors.itemKey = 'Khóa gồm 2 đến 50 ký tự: chữ thường không dấu, số và dấu gạch ngang.'
    } else if (items.some(item => item.itemKey === itemKey)) {
      errors.itemKey = 'Đã có mục dùng khóa này.'
    }
  }
  const displayName = draft.displayName.trim()
  if (!displayName) errors.displayName = 'Nhập tên hiển thị.'
  else if (displayName.length > MAX_TEXT) errors.displayName = `Tên tối đa ${MAX_TEXT} ký tự.`
  if (!draft.category) errors.category = 'Chọn nhóm cho ứng dụng.'

  const others = items.filter(item => item.itemKey !== itemKey)
  const processNames = lines(draft.processNames, processKey)
  const windowTitleKeywords = lines(draft.windowTitleKeywords, keywordKey)
  const processError = identifierErrors(processNames, 'tên tiến trình', processKey, others, item => item.processNames)
  const keywordError = identifierErrors(windowTitleKeywords, 'từ khóa', keywordKey, others,
    item => item.windowTitleKeywords)
  if (processError) errors.processNames = processError
  if (keywordError) errors.windowTitleKeywords = keywordError
  if (processNames.length === 0 && windowTitleKeywords.length === 0) {
    errors.processNames = 'Nhập ít nhất một tên tiến trình hoặc một từ khóa tiêu đề.'
  }
  if (Object.keys(errors).length > 0 || !draft.category) return { errors, body: null }
  return { errors, body: { itemKey, displayName, category: draft.category, processNames, windowTitleKeywords } }
}

/** fieldErrors của server về ô của form: `processNames[2]` thành `processNames`. */
export function catalogFieldOf(field: string): CatalogField | null {
  const name = field.replace(/\[\d+\]$/, '')
  return ['itemKey', 'displayName', 'category', 'processNames', 'windowTitleKeywords'].includes(name)
    ? name as CatalogField : null
}
