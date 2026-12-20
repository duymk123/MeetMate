// Danh mục ứng dụng lưu ở userData/app-catalog.json (mục "Lưu trên máy" của desktop.md), để mỗi lần mở phiên giám sát
// không phải tải lại. File chỉ có khóa mục, loại, tên tiến trình và chuỗi tiêu đề cần nhận, không có dữ liệu người dùng.

import { readFile, rename, writeFile } from 'node:fs/promises'
import type { AppCatalogParams } from '../../shared/ipc'
import { appCatalogSchema } from '../../shared/ipc-schemas'

export interface CatalogStore {
  /** `null` khi chưa có, file hỏng hoặc không đọc được: renderer sẽ tải lại. */
  load(): Promise<AppCatalogParams | null>
  /** Không ghi được ra đĩa thì vẫn giữ trong bộ nhớ cho lần chạy này. */
  save(catalog: AppCatalogParams): Promise<void>
}

export function createCatalogStore(filePath: string, warn: (message: string) => void): CatalogStore {
  let cached: AppCatalogParams | null = null
  return {
    async load() {
      if (cached) return cached
      try {
        const parsed = appCatalogSchema.safeParse(JSON.parse(await readFile(filePath, 'utf8')))
        if (parsed.success) cached ??= parsed.data
      } catch {
        // Chưa có file hoặc file hỏng.
      }
      return cached
    },

    async save(catalog) {
      cached = catalog
      try {
        // Ghi file tạm rồi đổi tên, để tắt máy giữa chừng không để lại file dở.
        const temp = `${filePath}.tmp`
        await writeFile(temp, JSON.stringify(catalog))
        await rename(temp, filePath)
      } catch {
        warn('Không lưu được danh mục ứng dụng')
      }
    },
  }
}
