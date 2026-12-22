// @vitest-environment node
import { mkdtemp, rm, writeFile } from 'node:fs/promises'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { expect, it } from 'vitest'
import { IPC, type IpcResult, type RecordingFile } from '../../shared/ipc'
import { registerRecordingIpc } from './recording'

it('chỉ đọc file đã chọn từ cửa sổ tin cậy, giới hạn mỗi phần và thu hồi quyền đọc', async () => {
  const folder = await mkdtemp(join(tmpdir(), 'meetmate-'))
  const path = join(folder, 'thu.wav')
  try {
    await writeFile(path, Uint8Array.of(1, 2, 3))
    const handlers = new Map<string, (trusted: boolean, ...args: unknown[]) => unknown>()
    const clear = registerRecordingIpc<boolean>({ handle: (key, fn) => handlers.set(key, fn) },
      trusted => trusted, async () => path)
    const pick = handlers.get(IPC.pickRecording)!
    const read = handlers.get(IPC.readPart)!
    expect(await pick(false)).toMatchObject({ ok: false })
    expect(await pick(true, path)).toMatchObject({ ok: false })
    const selected = await pick(true) as IpcResult<RecordingFile>
    if (!selected.ok) throw new Error('Không chọn được file')
    expect(selected.value).toEqual({ name: 'thu.wav', fileId: expect.any(String), sizeBytes: 3 })
    const part = { fileId: selected.value.fileId, offset: 0, length: 2 }
    expect(await read(false, part)).toMatchObject({ ok: false })
    for (const change of [{ path }, { offset: -1 }, { fileId: 'fake' }, { length: 4 }, { length: 8388609 }]) {
      expect(await read(true, { ...part, ...change })).toMatchObject({ ok: false })
    }
    expect(await read(true, part)).toEqual({ ok: true, value: Uint8Array.of(1, 2).buffer })
    expect(await read(true, { ...part, offset: 2, length: 1 })).toMatchObject({ ok: true })
    expect(await read(true, part)).toMatchObject({ ok: false })
    const again = await pick(true) as IpcResult<RecordingFile>
    clear()
    expect(again.ok && await read(true, { ...part, fileId: again.value.fileId })).toMatchObject({ ok: false })
  } finally {
    await rm(path, { force: true })
    await rm(folder, { recursive: true })
  }
})
