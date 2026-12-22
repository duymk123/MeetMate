import { api } from '@/lib/api/client'
import type { ErrorMessages } from '@/lib/api/errors'
import type { AppCatalog, AppCategory, CatalogItem, FocusLevel, SignalType } from '@/lib/api/focus'

// UC-ADM-03 ở SCR-19, tab "Giám sát": ngưỡng các mức và danh mục ứng dụng (focus-service-openapi.yaml, tag Admin).

export type Threshold = { nudgeAfterSeconds: number; warnAfterSeconds: number }
export type LevelThresholds = Record<FocusLevel, Record<SignalType, Threshold>>

export type FocusSettings = {
  levels: LevelThresholds
  disputeWindowDays: number
  reviewWindowDays: number
  updatedAt?: string
  updatedBy?: string | null
  version: number
}

export type UpdateFocusSettings = Pick<FocusSettings, 'levels' | 'disputeWindowDays' | 'reviewWindowDays' | 'version'>

/** Body thêm và sửa mục. `version` bắt buộc khi sửa. */
export type CatalogItemBody = {
  itemKey: string
  displayName: string
  category: AppCategory
  processNames: string[]
  windowTitleKeywords: string[]
  version?: number
}

export const adminFocusKeys = {
  settings: ['admin', 'focus', 'settings'] as const,
  catalog: ['admin', 'focus', 'catalog'] as const,
}

const settingsErrors: ErrorMessages = {
  CONCURRENT_UPDATE: 'Cấu hình vừa được người khác đổi. Đã tải lại bản mới, hãy sửa lại.',
}

const catalogErrors: ErrorMessages = {
  CATALOG_ITEM_EXISTS: 'Đã có mục dùng khóa này.',
  CATALOG_ITEM_PROTECTED: 'Không xóa được ứng dụng họp có sẵn.',
  CONCURRENT_UPDATE: 'Mục này vừa được người khác sửa. Đã tải lại danh mục, hãy sửa lại.',
  NOT_FOUND: 'Mục này không còn trong danh mục. Đã tải lại danh mục.',
}

const itemPath = (itemKey: string) => '/admin/focus/app-catalog/items/' + encodeURIComponent(itemKey)

export const adminFocusApi = {
  settings: () => api<FocusSettings>('/admin/focus/settings'),
  /** Cuộc họp đã bắt đầu giữ ngưỡng đã khóa; báo cáo đã tạo giữ hạn đã tính. */
  saveSettings: (body: UpdateFocusSettings) =>
    api<FocusSettings>('/admin/focus/settings', { method: 'PUT', body, errorMessages: settingsErrors }),
  catalog: () => api<AppCatalog>('/admin/focus/app-catalog/items'),
  createItem: (body: CatalogItemBody) =>
    api<CatalogItem>('/admin/focus/app-catalog/items', { method: 'POST', body, errorMessages: catalogErrors }),
  updateItem: (itemKey: string, body: CatalogItemBody) =>
    api<CatalogItem>(itemPath(itemKey), { method: 'PUT', body, errorMessages: catalogErrors }),
  deleteItem: (itemKey: string) => api<void>(itemPath(itemKey), { method: 'DELETE', errorMessages: catalogErrors }),
}
