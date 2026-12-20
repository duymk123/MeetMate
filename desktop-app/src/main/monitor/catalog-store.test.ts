import { mkdtemp, readFile, rm, writeFile } from 'node:fs/promises'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createCatalogStore } from './catalog-store'

const CATALOG = {
  catalogVersion: 4,
  items: [{ itemKey: 'youtube', category: 'VIDEO' as const, processNames: [], windowTitleKeywords: ['YouTube'] }],
}
let directory: string

beforeEach(async () => {
  directory = await mkdtemp(join(tmpdir(), 'meetmate-catalog-'))
})

afterEach(async () => {
  await rm(directory, { recursive: true, force: true })
})

it('lưu rồi mở lại app vẫn đọc được', async () => {
  const path = join(directory, 'app-catalog.json')
  expect(await createCatalogStore(path, vi.fn()).load()).toBeNull()
  await createCatalogStore(path, vi.fn()).save(CATALOG)
  expect(await createCatalogStore(path, vi.fn()).load()).toEqual(CATALOG)
  expect(JSON.parse(await readFile(path, 'utf8'))).toEqual(CATALOG)
})

it('file hỏng hoặc sai dạng thì coi như chưa có', async () => {
  const path = join(directory, 'app-catalog.json')
  await writeFile(path, '{"catalogVersion": 4, "items": [')
  expect(await createCatalogStore(path, vi.fn()).load()).toBeNull()
  await writeFile(path, '{"catalogVersion": 4}')
  expect(await createCatalogStore(path, vi.fn()).load()).toBeNull()
})

it('không ghi được ra đĩa thì vẫn dùng được trong lần chạy này', async () => {
  const warn = vi.fn()
  const store = createCatalogStore(join(directory, 'khong-co-thu-muc', 'app-catalog.json'), warn)
  await store.save(CATALOG)
  expect(await store.load()).toEqual(CATALOG)
  expect(warn).toHaveBeenCalledTimes(1)
})
