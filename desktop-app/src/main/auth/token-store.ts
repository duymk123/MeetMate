// C08: refresh token mã hóa bằng safeStorage (DPAPI trên Windows), ghi ở userData/session.bin.
// Máy không mã hóa được thì không ghi gì ra đĩa (UC-AUTH-02 E4, mục "Phiên đăng nhập" của desktop.md).
// Dùng API async của safeStorage: bản đồng bộ đã lỗi thời từ Electron 45.

import { readFile, rename, rm, writeFile } from 'node:fs/promises'

/** Phần safeStorage của Electron mà store cần, để test truyền bản giả. */
export interface SafeStorageLike {
  isAsyncEncryptionAvailable(): Promise<boolean>
  encryptStringAsync(plainText: string): Promise<Buffer>
  decryptStringAsync(encrypted: Buffer): Promise<{ shouldReEncrypt: boolean; result: string }>
}

export interface TokenStore {
  canPersist(): Promise<boolean>
  /** Refresh token đã lưu, hoặc null khi chưa có hay không giải mã được. */
  load(): Promise<string | null>
  /** Trả false khi máy không mã hóa được, lúc đó không ghi file. */
  save(refreshToken: string): Promise<boolean>
  clear(): Promise<void>
}

function isMissing(error: unknown): boolean {
  return typeof error === 'object' && error !== null && 'code' in error && error.code === 'ENOENT'
}

export function createTokenStore(filePath: string, safeStorage: SafeStorageLike): TokenStore {
  const clear = (): Promise<void> => rm(filePath, { force: true })
  const canPersist = (): Promise<boolean> => safeStorage.isAsyncEncryptionAvailable()

  async function save(refreshToken: string): Promise<boolean> {
    if (!(await canPersist())) return false
    // Ghi file tạm rồi đổi tên, để tắt máy giữa chừng không để lại file dở.
    const temp = `${filePath}.tmp`
    await writeFile(temp, await safeStorage.encryptStringAsync(refreshToken), { mode: 0o600 })
    await rename(temp, filePath)
    return true
  }

  return {
    canPersist,
    save,
    clear,

    async load() {
      let encrypted: Buffer
      try {
        encrypted = await readFile(filePath)
      } catch (error) {
        if (isMissing(error)) return null
        throw error
      }
      if (!(await canPersist())) return null
      try {
        const { result, shouldReEncrypt } = await safeStorage.decryptStringAsync(encrypted)
        if (result) {
          // Khóa mã hóa của hệ điều hành đã đổi: ghi lại bằng khóa mới.
          if (shouldReEncrypt) await save(result)
          return result
        }
      } catch {
        // File hỏng hoặc của tài khoản Windows khác: bỏ đi, người dùng đăng nhập lại.
      }
      await clear()
      return null
    },
  }
}
