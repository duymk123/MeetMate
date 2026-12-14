import type { ReactNode } from 'react'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'

interface ScreenPlaceholderProps {
  screen: string
  title: string
  useCases: string
  owner: string
  children?: ReactNode
}

/** Trang giữ chỗ của khung. Người phụ trách màn hình xóa và thay bằng màn hình thật. */
export function ScreenPlaceholder({ screen, title, useCases, owner, children }: ScreenPlaceholderProps) {
  return (
    <Card>
      <CardHeader>
        <CardTitle>{title}</CardTitle>
        <CardDescription>
          {screen} · {useCases} · {owner} làm
        </CardDescription>
      </CardHeader>
      <CardContent className="space-y-4 text-sm text-muted-foreground">
        <p>Trang giữ chỗ của khung desktop (NEN-DESK-01). Người phụ trách thay bằng màn hình thật.</p>
        {children}
      </CardContent>
    </Card>
  )
}
