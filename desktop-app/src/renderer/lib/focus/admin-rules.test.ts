import { describe, expect, it } from 'vitest'
import type { LevelThresholds } from '@/lib/api/admin-focus'
import type { CatalogItem } from '@/lib/api/focus'
import {
  catalogFieldOf, checkCatalogItem, fromThresholdDraft, parseSeconds, sameThresholds, thresholdErrors, thresholdPath,
  toThresholdDraft, type CatalogDraft,
} from '@/lib/focus/admin-rules'

const signals = (nudge: number, warn: number, idleNudge: number, idleWarn: number) => ({
  S1_OFF_MEETING_APP: { nudgeAfterSeconds: nudge, warnAfterSeconds: warn },
  S2_ABSENT: { nudgeAfterSeconds: nudge, warnAfterSeconds: warn },
  S3_NOT_LOOKING: { nudgeAfterSeconds: nudge, warnAfterSeconds: warn },
  S4_IDLE_SILENT: { nudgeAfterSeconds: idleNudge, warnAfterSeconds: idleWarn },
})

// Giá trị seed V14 (focus-engine.md, mục "Ngưỡng theo mức").
const V14: LevelThresholds = {
  LIGHT: signals(120, 240, 600, 600),
  MEDIUM: signals(60, 120, 300, 300),
  STRICT: signals(30, 60, 150, 150),
}

describe('ngưỡng theo mức', () => {
  it('đọc số giây nguyên từ 10 đến 1800', () => {
    expect(parseSeconds('10')).toBe(10)
    expect(parseSeconds(' 1800 ')).toBe(1800)
    for (const text of ['9', '1801', '12.5', '', '-20', '1e2', '30s']) expect(parseSeconds(text)).toBeNull()
  })

  it('bản nháp từ server đổi ngược lại đúng như cũ', () => {
    const draft = toThresholdDraft(V14)
    expect(thresholdErrors(draft)).toEqual({})
    expect(fromThresholdDraft(draft)).toEqual(V14)
    expect(sameThresholds(draft, V14)).toBe(true)
    draft.MEDIUM.S2_ABSENT.warnAfterSeconds = '121'
    expect(sameThresholds(draft, V14)).toBe(false)
  })

  it('báo ô sai ở mức ngắn hơn của cặp sai thứ tự, bằng nhau thì được', () => {
    const draft = toThresholdDraft(V14)
    draft.STRICT.S1_OFF_MEETING_APP.nudgeAfterSeconds = '61'
    draft.MEDIUM.S4_IDLE_SILENT.warnAfterSeconds = '601'
    draft.STRICT.S2_ABSENT.warnAfterSeconds = '120'
    expect(thresholdErrors(draft)).toEqual({
      [thresholdPath('STRICT', 'S1_OFF_MEETING_APP', 'nudgeAfterSeconds')]:
        'Nhắc sau của mức Chặt không được dài hơn mức Vừa (60 giây).',
      [thresholdPath('MEDIUM', 'S4_IDLE_SILENT', 'warnAfterSeconds')]:
        'Cảnh báo thêm của mức Vừa không được dài hơn mức Nhẹ (600 giây).',
    })
    expect(fromThresholdDraft(draft)).toBeNull()
  })

  it('ô ngoài khoảng chỉ báo lỗi khoảng, không so thứ tự', () => {
    const draft = toThresholdDraft(V14)
    draft.STRICT.S3_NOT_LOOKING.nudgeAfterSeconds = '5000'
    draft.MEDIUM.S3_NOT_LOOKING.nudgeAfterSeconds = ''
    expect(thresholdErrors(draft)).toEqual({
      'levels.STRICT.S3_NOT_LOOKING.nudgeAfterSeconds': 'Nhập số giây từ 10 đến 1800.',
      'levels.MEDIUM.S3_NOT_LOOKING.nudgeAfterSeconds': 'Nhập số giây từ 10 đến 1800.',
    })
  })
})

const ITEMS: CatalogItem[] = [
  { itemKey: 'zoom', displayName: 'Zoom', category: 'MEETING', processNames: ['Zoom.exe'], windowTitleKeywords: [], system: true, version: 0 },
  { itemKey: 'youtube', displayName: 'YouTube', category: 'VIDEO', processNames: [], windowTitleKeywords: ['YouTube'], version: 0 },
  { itemKey: 'games', displayName: 'Trò chơi web', category: 'GAME', processNames: [], windowTitleKeywords: ['Trò chơi'], version: 0 },
]

const draft = (change: Partial<CatalogDraft> = {}): CatalogDraft => ({
  itemKey: 'notion', displayName: 'Notion', category: 'WORK', processNames: 'Notion.exe', windowTitleKeywords: '',
  ...change,
})

describe('mục danh mục', () => {
  it('bỏ khoảng trắng hai đầu, dòng trống và dòng lặp', () => {
    expect(checkCatalogItem(draft({
      displayName: '  Notion ', processNames: ' Notion.exe \n\nnotion.EXE\nNotionHelper.exe',
      windowTitleKeywords: 'Notion – \n',
    }), ITEMS, null)).toEqual({
      errors: {},
      body: {
        itemKey: 'notion', displayName: 'Notion', category: 'WORK',
        processNames: ['Notion.exe', 'NotionHelper.exe'], windowTitleKeywords: ['Notion –'],
      },
    })
  })

  it('khóa mới phải đúng dạng và chưa có', () => {
    expect(checkCatalogItem(draft({ itemKey: 'Notion App' }), ITEMS, null).errors.itemKey)
      .toBe('Khóa gồm 2 đến 50 ký tự: chữ thường không dấu, số và dấu gạch ngang.')
    expect(checkCatalogItem(draft({ itemKey: 'youtube', processNames: 'yt.exe' }), ITEMS, null).errors.itemKey)
      .toBe('Đã có mục dùng khóa này.')
    // Sửa mục thì dùng khóa đang sửa, không xét ô khóa.
    expect(checkCatalogItem(draft({ itemKey: '', windowTitleKeywords: 'YouTube' }), ITEMS, 'youtube').body)
      .toMatchObject({ itemKey: 'youtube', windowTitleKeywords: ['YouTube'] })
  })

  it('tên tiến trình và từ khóa chỉ thuộc một mục, so như bộ phân loại trên máy', () => {
    const result = checkCatalogItem(draft({
      itemKey: 'zoom-web', processNames: 'ZOOM.exe', windowTitleKeywords: 'TRÒ CHƠI'.normalize('NFD'),
    }), ITEMS, null)
    expect(result.errors).toEqual({
      processNames: '“ZOOM.exe” đã có ở mục Zoom.',
      windowTitleKeywords: `“${'TRÒ CHƠI'.normalize('NFD')}” đã có ở mục Trò chơi web.`,
    })
    expect(result.body).toBeNull()
  })

  it('cần tên, nhóm và ít nhất một cách nhận diện', () => {
    expect(checkCatalogItem(draft({ displayName: ' ', category: '', processNames: ' \n ' }), ITEMS, null).errors)
      .toEqual({
        displayName: 'Nhập tên hiển thị.',
        category: 'Chọn nhóm cho ứng dụng.',
        processNames: 'Nhập ít nhất một tên tiến trình hoặc một từ khóa tiêu đề.',
      })
    const many = Array.from({ length: 21 }, (_, index) => `app${index}.exe`).join('\n')
    expect(checkCatalogItem(draft({ processNames: many }), ITEMS, null).errors.processNames)
      .toBe('Tối đa 20 tên tiến trình.')
    expect(checkCatalogItem(draft({ windowTitleKeywords: 'x'.repeat(101) }), ITEMS, null).errors.windowTitleKeywords)
      .toBe('Mỗi dòng tối đa 100 ký tự.')
  })

  it('đổi field của server về ô của form', () => {
    expect(catalogFieldOf('processNames[3]')).toBe('processNames')
    expect(catalogFieldOf('displayName')).toBe('displayName')
    expect(catalogFieldOf('version')).toBeNull()
  })
})
