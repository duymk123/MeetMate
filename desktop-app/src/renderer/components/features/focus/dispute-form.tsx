import { zodResolver } from '@hookform/resolvers/zod'
import { useId } from 'react'
import { useForm } from 'react-hook-form'
import { Button } from '@/components/ui/button'
import { Label } from '@/components/ui/label'
import { Textarea } from '@/components/ui/textarea'
import { disputeSchema, type DisputeValues } from '@/schemas/forms'

interface DisputeFormProps {
  busy: boolean
  onSubmit(reason: string): Promise<unknown>
  onCancel(): void
}

/** Nhập lý do giải trình (UC-FOCUS-07 bước 1). */
export function DisputeForm({ busy, onSubmit, onCancel }: DisputeFormProps) {
  const id = useId()
  const { register, handleSubmit, formState: { errors } } = useForm<DisputeValues>({
    resolver: zodResolver(disputeSchema),
    defaultValues: { reason: '' },
  })
  return (
    <form noValidate className="space-y-2"
      onSubmit={(event) => void handleSubmit(({ reason }) => onSubmit(reason))(event)}>
      <Label htmlFor={id}>Lý do giải trình</Label>
      <Textarea id={id} rows={3} autoFocus aria-invalid={!!errors.reason} aria-describedby={id + '-hint'}
        placeholder="Ví dụ: Em mở tài liệu thiết kế trên trình duyệt để trình bày" {...register('reason')} />
      <p id={id + '-hint'} className="text-xs text-muted-foreground">
        Chủ trì sẽ đọc lý do này. Mỗi cảnh báo chỉ giải trình được một lần.
      </p>
      {errors.reason && <p role="alert" className="text-sm text-destructive">{errors.reason.message}</p>}
      <div className="flex gap-2">
        <Button type="submit" size="sm" disabled={busy}>{busy ? 'Đang gửi…' : 'Gửi giải trình'}</Button>
        <Button type="button" size="sm" variant="outline" disabled={busy} onClick={onCancel}>Hủy</Button>
      </div>
    </form>
  )
}
