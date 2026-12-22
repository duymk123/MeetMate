import { randomUUID } from 'node:crypto'
import { open, stat } from 'node:fs/promises'
import { basename } from 'node:path'
import { IPC, type IpcResult, type RecordingFile } from '../../shared/ipc'
import { readPartSchema } from '../../shared/ipc-schemas'
import type { IpcHandlerRegistry } from './auth'

type Selection = RecordingFile & { path: string; modified: number; inode: number }

const rejected = (code: string): IpcResult<never> => ({ ok: false, error: { code, status: 400 } })

// Chỉ main biết đường dẫn. Mỗi cửa sổ chỉ có một lựa chọn, hết hiệu lực khi đọc hết hoặc đổi phiên.
export function registerRecordingIpc<E>(
  ipc: IpcHandlerRegistry<E>, trusted: (event: E) => boolean, choose: () => Promise<string | undefined>,
) {
  let selected: Selection | undefined
  let epoch = 0
  const clear = () => { selected = undefined; epoch++ }

  ipc.handle(IPC.pickRecording, async (event, ...args): Promise<IpcResult<RecordingFile | null>> => {
    if (!trusted(event) || args.length) return rejected('FORBIDDEN')
    const current = ++epoch
    try {
      const path = await choose()
      if (!path) return { ok: true, value: null }
      const info = await stat(path)
      const name = basename(path)
      if (!info.isFile() || !/\.(mp3|wav|m4a|webm)$/i.test(name) || name.length > 255 ||
        info.size < 1 || info.size > 524288000) return rejected('INVALID_AUDIO_FILE')
      if (epoch !== current || !trusted(event)) return rejected('FORBIDDEN')
      const value = { fileId: randomUUID(), name, sizeBytes: info.size }
      selected = { ...value, path, modified: info.mtimeMs, inode: info.ino }
      return { ok: true, value }
    } catch {
      return rejected('INVALID_AUDIO_FILE')
    }
  })

  ipc.handle(IPC.readPart, async (event, raw): Promise<IpcResult<ArrayBuffer>> => {
    const file = selected
    const parsed = readPartSchema.safeParse(raw)
    if (!trusted(event) || !file || !parsed.success || parsed.data.fileId !== file.fileId) return rejected('FORBIDDEN')
    const { offset, length } = parsed.data
    if (offset + length > file.sizeBytes) return rejected('VALIDATION_ERROR')
    try {
      const handle = await open(file.path, 'r')
      try {
        const info = await handle.stat()
        if (info.ino !== file.inode || info.size !== file.sizeBytes || info.mtimeMs !== file.modified) {
          return rejected('INVALID_AUDIO_FILE')
        }
        const value = new ArrayBuffer(length)
        const { bytesRead } = await handle.read(new Uint8Array(value), 0, length, offset)
        if (bytesRead !== length || selected !== file) return rejected('INVALID_AUDIO_FILE')
        if (offset + length === file.sizeBytes) clear()
        return { ok: true, value }
      } finally {
        await handle.close()
      }
    } catch {
      return rejected('INVALID_AUDIO_FILE')
    }
  })
  return clear
}
