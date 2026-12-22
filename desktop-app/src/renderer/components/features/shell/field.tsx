import type { ReactNode } from 'react'
import { Label } from '@/components/ui/label'

/** Nhãn, ô nhập, lời giải thích và lỗi của một trường. */
export function Field({ id, label, hint, error, children }: {
  id: string
  label: string
  hint?: ReactNode
  error?: string
  children: ReactNode
}) {
  return (
    <div className="space-y-1.5">
      <Label htmlFor={id}>{label}</Label>
      {children}
      {hint && <p className="text-sm text-muted-foreground">{hint}</p>}
      {error && <p role="alert" className="text-sm text-destructive">{error}</p>}
    </div>
  )
}
