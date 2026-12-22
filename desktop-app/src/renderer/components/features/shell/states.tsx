import type { LucideIcon } from 'lucide-react'
import type { ReactNode } from 'react'
import { Button } from '@/components/ui/button'

/** Trạng thái lỗi có nút thử lại (mục 17.5 COMMON-ARCHITECTURE). */
export function LoadError({ error, onRetry }: { error: Error; onRetry?: () => void }) {
  return (
    <div role="alert" className="flex flex-wrap items-center gap-3 rounded-lg border border-destructive/30 bg-destructive/5 p-4 text-sm">
      <p className="mr-auto">{error.message}</p>
      {onRetry && <Button size="sm" variant="outline" onClick={onRetry}>Thử lại</Button>}
    </div>
  )
}

/** Danh sách rỗng: nói rõ chỗ này sẽ có gì và làm gì tiếp. */
export function EmptyState({ icon: Icon, title, children }: { icon: LucideIcon; title: string; children?: ReactNode }) {
  return (
    <div className="flex flex-col items-center gap-2 rounded-lg border border-dashed border-input px-6 py-12 text-center">
      <Icon className="size-7 text-primary/70" strokeWidth={1.5} aria-hidden />
      <p className="font-medium">{title}</p>
      {children && <div className="max-w-[52ch] space-y-4 text-sm text-muted-foreground">{children}</div>}
    </div>
  )
}

export function Pager({ page, totalPages, onChange }: { page: number; totalPages: number; onChange(page: number): void }) {
  if (totalPages <= 1 && page === 0) return null
  return (
    <nav aria-label="Phân trang" className="flex items-center justify-end gap-3 text-sm">
      <Button variant="outline" size="sm" disabled={page === 0} onClick={() => onChange(page - 1)}>Trang trước</Button>
      <span className="tabular-nums">Trang {page + 1}/{Math.max(totalPages, page + 1)}</span>
      <Button variant="outline" size="sm" disabled={page + 1 >= totalPages} onClick={() => onChange(page + 1)}>Trang sau</Button>
    </nav>
  )
}
