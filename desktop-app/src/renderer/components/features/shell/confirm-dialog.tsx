import type { ReactNode } from 'react'
import { Button } from '@/components/ui/button'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogTitle } from '@/components/ui/dialog'

/** Hỏi lại trước thao tác khó hoàn tác. Bên gọi đóng hộp khi làm xong. */
export function ConfirmDialog({ open, title, description, confirmLabel, cancelLabel = 'Để sau', destructive, busy, onConfirm, onClose, children }: {
  open: boolean
  title: string
  description: ReactNode
  confirmLabel: string
  cancelLabel?: string
  destructive?: boolean
  busy?: boolean
  onConfirm(): void
  onClose(): void
  children?: ReactNode
}) {
  return (
    <Dialog open={open} onOpenChange={(next) => { if (!next && !busy) onClose() }}>
      <DialogContent>
        <DialogTitle>{title}</DialogTitle>
        <DialogDescription asChild><div>{description}</div></DialogDescription>
        {children}
        <DialogFooter>
          <Button variant="outline" disabled={busy} onClick={onClose}>{cancelLabel}</Button>
          <Button variant={destructive ? 'destructive' : 'default'} disabled={busy} onClick={onConfirm}>{confirmLabel}</Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}
