// @vitest-environment node
import { mkdtemp, readFile, rm } from 'node:fs/promises'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { expect, it, vi } from 'vitest'
import { IPC } from '../../shared/ipc'
import { registerQuitGuardIpc } from './quit-guard'
import { registerSaveIpc, safeFileName } from './save'

type Handler = (trusted: boolean, ...args: unknown[]) => unknown

it('tên file bỏ ký tự cấm, đuôi luôn theo kiểu file', () => {
  expect(safeFileName('2026-12-22-Họp: tuần/3?.pdf', 'pdf')).toBe('2026-12-22-Họp tuần 3.pdf')
  expect(safeFileName('..\\..\\virus.exe', 'md')).toBe('virus.exe.md')
  expect(safeFileName('???', 'docx')).toBe('bien-ban.docx')
})

it('file:save chỉ ghi khi trang tin cậy, đúng kiểu file và người dùng chọn chỗ lưu', async () => {
  const folder = await mkdtemp(join(tmpdir(), 'meetmate-save-'))
  const path = join(folder, 'bien-ban.md')
  try {
    const handlers = new Map<string, Handler>()
    const choose = vi.fn(async (): Promise<string | undefined> => path)
    registerSaveIpc<boolean>({ handle: (key, fn) => handlers.set(key, fn) }, (trusted) => trusted, choose)
    const save = handlers.get(IPC.fileSave)!
    const params = { suggestedName: 'a.md', mimeType: 'text/markdown', bytes: Uint8Array.of(65, 66).buffer }
    expect(await save(false, params)).toMatchObject({ ok: false, error: { code: 'FORBIDDEN' } })
    expect(await save(true, { ...params, mimeType: 'application/x-msdownload' })).toMatchObject({ ok: false })
    expect(await save(true, { ...params, bytes: new ArrayBuffer(0) })).toMatchObject({ ok: false })
    expect(choose).not.toHaveBeenCalled()
    expect(await save(true, params)).toEqual({ ok: true, value: { saved: true } })
    expect(await readFile(path, 'utf8')).toBe('AB')
    choose.mockResolvedValue(undefined)
    expect(await save(true, params)).toEqual({ ok: true, value: { saved: false } })
    choose.mockResolvedValue(join(folder, 'khong-co', 'x.md'))
    expect(await save(true, params)).toMatchObject({ ok: false, error: { code: 'FILE_SAVE_FAILED' } })
  } finally {
    await rm(folder, { recursive: true, force: true })
  }
})

it('app:quit-guard bỏ qua tham số sai và từ chối trang lạ', () => {
  const handlers = new Map<string, Handler>()
  const set = vi.fn()
  registerQuitGuardIpc<boolean>({ handle: (key, fn) => handlers.set(key, fn) }, (trusted) => trusted, set)
  const guard = handlers.get(IPC.quitGuard)!
  expect(() => guard(false, { inMeeting: true })).toThrow()
  guard(true, { inMeeting: 'yes' })
  expect(set).not.toHaveBeenCalled()
  guard(true, { inMeeting: true })
  expect(set).toHaveBeenCalledWith(true)
})
