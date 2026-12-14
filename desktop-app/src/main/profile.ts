import { join } from 'node:path'

// MEETMATE_PROFILE cho phép chạy hai tài khoản trên một máy khi dev (mục "Biến môi trường" của desktop.md).
// Mỗi profile có thư mục userData riêng, nên refresh token, khóa một instance và cache tách nhau.

const PROFILE_PATTERN = /^[a-z0-9-]{1,32}$/

export type ProfileResult =
  | { kind: 'default' }
  | { kind: 'profile'; name: string }
  | { kind: 'invalid'; reason: string }

/** Bản cài bỏ qua biến này. Tên chỉ gồm chữ thường, số, dấu gạch, tối đa 32 ký tự. */
export function resolveProfile(raw: string | undefined, isPackaged: boolean): ProfileResult {
  if (isPackaged || raw === undefined || raw === '') return { kind: 'default' }
  if (!PROFILE_PATTERN.test(raw)) {
    return { kind: 'invalid', reason: 'MEETMATE_PROFILE chỉ gồm a-z, 0-9, dấu gạch, tối đa 32 ký tự' }
  }
  return { kind: 'profile', name: raw }
}

/** Thư mục userData của profile: <appData>/MeetMate-<profile>. */
export function profileUserDataDir(appDataDir: string, profile: string): string {
  return join(appDataDir, `MeetMate-${profile}`)
}
