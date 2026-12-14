import { join } from 'node:path'
import { describe, expect, it } from 'vitest'
import { profileUserDataDir, resolveProfile } from './profile'

describe('resolveProfile', () => {
  it('không đặt biến thì dùng thư mục mặc định', () => {
    expect(resolveProfile(undefined, false)).toEqual({ kind: 'default' })
    expect(resolveProfile('', false)).toEqual({ kind: 'default' })
  })

  it('nhận tên hợp lệ ở bản dev', () => {
    expect(resolveProfile('minh', false)).toEqual({ kind: 'profile', name: 'minh' })
    expect(resolveProfile('duy-2', false)).toEqual({ kind: 'profile', name: 'duy-2' })
  })

  it('bản cài bỏ qua biến', () => {
    expect(resolveProfile('minh', true)).toEqual({ kind: 'default' })
  })

  it('từ chối tên có thể thoát khỏi thư mục appData', () => {
    for (const raw of ['../x', 'a/b', 'a\\b', 'Minh', 'a b', 'x'.repeat(33), '.']) {
      expect(resolveProfile(raw, false).kind).toBe('invalid')
    }
  })
})

describe('profileUserDataDir', () => {
  it('ghép thư mục MeetMate-<profile> trong appData', () => {
    expect(profileUserDataDir('C:\\Users\\a\\AppData\\Roaming', 'minh')).toBe(
      join('C:\\Users\\a\\AppData\\Roaming', 'MeetMate-minh'),
    )
  })
})
