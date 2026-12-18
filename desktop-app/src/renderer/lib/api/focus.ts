import { api } from './client'
import type { ErrorMessages } from './errors'

export type AppCategory = 'MEETING' | 'WORK' | 'SOCIAL' | 'VIDEO' | 'GAME' | 'OTHER'

/** CatalogItem của focus-service. processNames, windowTitleKeywords chỉ dùng để nhận diện trên máy. */
export type CatalogItem = {
  itemKey: string
  displayName: string
  category: AppCategory
  processNames: string[]
  windowTitleKeywords: string[]
  system?: boolean
  version?: number
}

export type AppCatalog = { catalogVersion: number; items: CatalogItem[] }

const unavailable = 'Không tải được danh mục ứng dụng. Vui lòng thử lại.'
const focusErrors: ErrorMessages = {
  NETWORK_ERROR: unavailable,
  SERVICE_UNAVAILABLE: unavailable,
  GATEWAY_TIMEOUT: unavailable,
  INTERNAL_ERROR: unavailable,
}

export const focusApi = {
  /** Danh mục ứng dụng mới nhất (UC-FOCUS-02, UC-TEAM-06). */
  appCatalog: () => api<AppCatalog>('/focus/app-catalog', { errorMessages: focusErrors }),
}
