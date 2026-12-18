import { mkdtemp, readFile, rm, stat, writeFile } from 'node:fs/promises'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { createTokenStore, type SafeStorageLike } from './token-store'

// safeStorage giả: đảo byte rồi thêm tiền tố, đủ để kiểm file không chứa token dạng đọc được.
function fakeSafeStorage(available = true, shouldReEncrypt = false): SafeStorageLike & { encrypted: number } {
  const storage = {
    encrypted: 0,
    isAsyncEncryptionAvailable: async () => available,
    encryptStringAsync: async (text: string) => {
      storage.encrypted += 1
      return Buffer.concat([Buffer.from('ENC:'), Buffer.from(text).reverse()])
    },
    decryptStringAsync: async (data: Buffer) => {
      if (!data.subarray(0, 4).equals(Buffer.from('ENC:'))) throw new Error('không giải mã được')
      return { shouldReEncrypt, result: Buffer.from(data.subarray(4)).reverse().toString() }
    },
  }
  return storage
}

let dir: string
let file: string

beforeEach(async () => {
  dir = await mkdtemp(join(tmpdir(), 'meetmate-token-store-'))
  file = join(dir, 'session.bin')
})

afterEach(async () => {
  await rm(dir, { recursive: true, force: true })
})

describe('createTokenStore', () => {
  it('ghi token đã mã hóa, đọc lại được, file không chứa token gốc', async () => {
    const store = createTokenStore(file, fakeSafeStorage())
    expect(await store.save('refresh-token-bi-mat')).toBe(true)
    expect((await readFile(file)).toString()).not.toContain('refresh-token-bi-mat')
    expect(await store.load()).toBe('refresh-token-bi-mat')
  })

  it('chưa có file thì không có phiên', async () => {
    expect(await createTokenStore(file, fakeSafeStorage()).load()).toBeNull()
  })

  it('máy không mã hóa được thì không ghi gì ra đĩa (UC-AUTH-02 E4)', async () => {
    const store = createTokenStore(file, fakeSafeStorage(false))
    expect(await store.canPersist()).toBe(false)
    expect(await store.save('refresh-token')).toBe(false)
    await expect(stat(file)).rejects.toThrow()
  })

  it('file hỏng thì bỏ đi và coi như chưa đăng nhập', async () => {
    await writeFile(file, 'rác')
    expect(await createTokenStore(file, fakeSafeStorage()).load()).toBeNull()
    await expect(stat(file)).rejects.toThrow()
  })

  it('khóa của hệ điều hành đã đổi thì mã hóa lại khi đọc', async () => {
    const storage = fakeSafeStorage(true, true)
    const store = createTokenStore(file, storage)
    await store.save('refresh-token')
    expect(await store.load()).toBe('refresh-token')
    expect(storage.encrypted).toBe(2)
  })

  it('xóa phiên kể cả khi file không còn', async () => {
    const store = createTokenStore(file, fakeSafeStorage())
    await store.save('refresh-token')
    await store.clear()
    await store.clear()
    expect(await store.load()).toBeNull()
  })
})
