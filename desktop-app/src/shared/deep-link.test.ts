import { describe, expect, it } from 'vitest'
import { parseDeepLink } from './deep-link'

const ID = '0d6f2a1c-5b1e-4c2a-9f1e-2b7f6c0d9a11'

describe('parseDeepLink', () => {
  it.each([
    ['meetmate://teams', '/teams'],
    [`meetmate://teams/${ID}`, `/teams/${ID}`],
    [`meetmate://meetings/${ID}`, `/meetings/${ID}`],
    [`meetmate://meetings/${ID}/minutes`, `/meetings/${ID}/minutes`],
    [`meetmate://meetings/${ID}/task-suggestions`, `/meetings/${ID}/task-suggestions`],
    [`meetmate://meetings/${ID}/focus-report`, `/meetings/${ID}/focus-report`],
    [`meetmate://tasks/${ID}`, `/tasks/${ID}`],
    ['meetmate://focus/me', '/focus/me'],
    ['meetmate://notifications', '/notifications'],
  ])('nhận %s', (link, path) => {
    expect(parseDeepLink(link)).toBe(path)
  })

  it('bỏ "/" Windows thêm ở cuối, đổi id về chữ thường, nhận scheme viết hoa', () => {
    expect(parseDeepLink('meetmate://teams/')).toBe('/teams')
    expect(parseDeepLink(`MEETMATE://meetings/${ID.toUpperCase()}/minutes`)).toBe(`/meetings/${ID}/minutes`)
  })

  it.each([
    'meetmate://meetings/123/minutes',
    'meetmate://meetings/../teams',
    `meetmate://meetings/${ID}/transcript`,
    `meetmate://meetings/${ID}?x=1`,
    `meetmate://meetings/${ID}#minutes`,
    'meetmate://teams//',
    'meetmate://',
    'meetmate:teams',
    'https://teams',
    'meetmate://admin',
    `meetmate://tasks/${ID}/${'a'.repeat(600)}`,
  ])('bỏ qua %s', (link) => {
    expect(parseDeepLink(link)).toBeNull()
  })
})
