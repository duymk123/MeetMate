import { writeFile } from 'node:fs/promises'
import { IPC, type IpcResult } from '../../shared/ipc'
import { SAVE_TYPES, saveFileSchema } from '../../shared/ipc-schemas'
import type { IpcHandlerRegistry } from './auth'

const rejected = (code: string): IpcResult<never> => ({ ok: false, error: { code, status: 400 } })

// Ký tự cấm trong tên file Windows, kể cả ký tự điều khiển.
// eslint-disable-next-line no-control-regex
const FORBIDDEN = /[<>:"/\\|?*\u0000-\u001f]/g

/** Tên gợi ý chỉ còn phần tên, đuôi luôn theo kiểu file, để không ghi ra file chạy được. */
export function safeFileName(name: string, extension: string): string {
  const base = name.replace(FORBIDDEN, ' ').replace(/\.(md|docx|pdf)$/i, '').replace(/\s+/g, ' ').replace(/^[. ]+|[. ]+$/g, '')
  return (base.slice(0, 150) || 'bien-ban') + '.' + extension
}

/** Kênh file:save (UC-SUM-06 bước 3). Người dùng chọn chỗ lưu trong hộp thoại, renderer không biết đường dẫn. */
export function registerSaveIpc<E>(
  ipc: IpcHandlerRegistry<E>,
  trusted: (event: E) => boolean,
  choose: (defaultPath: string, extension: string) => Promise<string | undefined>,
): void {
  ipc.handle(IPC.fileSave, async (event, raw): Promise<IpcResult<{ saved: boolean }>> => {
    if (!trusted(event)) return rejected('FORBIDDEN')
    const parsed = saveFileSchema.safeParse(raw)
    if (!parsed.success) return rejected('VALIDATION_ERROR')
    const { suggestedName, mimeType, bytes } = parsed.data
    const extension = SAVE_TYPES[mimeType]
    try {
      const path = await choose(safeFileName(suggestedName, extension), extension)
      if (!path) return { ok: true, value: { saved: false } }
      await writeFile(path, new Uint8Array(bytes))
      return { ok: true, value: { saved: true } }
    } catch {
      return rejected('FILE_SAVE_FAILED')
    }
  })
}
