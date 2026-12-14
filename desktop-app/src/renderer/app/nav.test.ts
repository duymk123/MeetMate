import { Settings, Users } from 'lucide-react'
import { describe, expect, it } from 'vitest'
import { visibleNavItems, type NavItem } from '@/app/nav'

const items: NavItem[] = [
  { to: '/teams', label: 'Nhóm', icon: Users, screen: 'SCR-05' },
  { to: '/admin', label: 'Quản trị', icon: Settings, screen: 'SCR-19', roles: ['ADMIN'] },
]

describe('visibleNavItems', () => {
  it('USER không thấy mục chỉ dành cho ADMIN', () => {
    expect(visibleNavItems(items, ['USER']).map((item) => item.to)).toEqual(['/teams'])
  })

  it('ADMIN thấy đủ', () => {
    expect(visibleNavItems(items, ['USER', 'ADMIN']).map((item) => item.to)).toEqual(['/teams', '/admin'])
  })
})
