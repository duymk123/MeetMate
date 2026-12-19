import { zodResolver } from '@hookform/resolvers/zod'
import { useId } from 'react'
import { Controller, useForm } from 'react-hook-form'
import { toast } from 'sonner'
import { WarningItem } from '@/components/features/focus/warning-item'
import { Button } from '@/components/ui/button'
import { Label } from '@/components/ui/label'
import { RadioGroup, RadioGroupItem } from '@/components/ui/radio-group'
import { Textarea } from '@/components/ui/textarea'
import { useAction } from '@/hooks/use-api'
import { focusApi, type WarningDto } from '@/lib/api/focus'
import { disputeResolutionSchema, type DisputeResolutionValues } from '@/schemas/forms'

const DECISIONS = [
  { value: 'UPHOLD', label: 'Giữ cảnh báo', hint: 'Cảnh báo vẫn tính vào báo cáo.' },
  { value: 'DISMISS', label: 'Bỏ cảnh báo', hint: 'Cảnh báo không tính nữa, báo cáo của người này được tính lại.' },
] as const

interface ResolveDisputeFormProps {
  warning: WarningDto
  /** Gọi cả khi lỗi: trạng thái hoặc hạn xử lý có thể đã đổi, SCR-16 tải lại báo cáo. */
  onSettled(): void
}

/** Chủ trì đọc giải trình rồi giữ hoặc bỏ cảnh báo (UC-FOCUS-08). Đặt trong SCR-16. */
export function ResolveDisputeForm({ warning, onSettled }: ResolveDisputeFormProps) {
  const id = useId()
  const { busy, run } = useAction()
  const { register, control, handleSubmit, formState: { errors } } = useForm<DisputeResolutionValues>({
    resolver: zodResolver(disputeResolutionSchema),
    defaultValues: { response: '' },
  })

  async function submit({ decision, response }: DisputeResolutionValues) {
    await run(
      () => focusApi.resolveDispute(warning.warningId, response ? { decision, response } : { decision }),
      () => toast.success(decision === 'DISMISS' ? 'Đã bỏ cảnh báo.' : 'Đã giữ cảnh báo.'),
    )
    onSettled()
  }

  if (warning.status !== 'DISPUTED') return <WarningItem warning={warning} />
  return (
    <WarningItem warning={warning}>
      <form noValidate className="space-y-3" onSubmit={(event) => void handleSubmit(submit)(event)}>
        <Controller control={control} name="decision" render={({ field }) => (
          <RadioGroup aria-label="Quyết định" value={field.value ?? ''} onValueChange={field.onChange}>
            {DECISIONS.map(({ value, label, hint }) => (
              <div key={value} className="flex items-start gap-2">
                <RadioGroupItem id={id + value} value={value} aria-describedby={id + value + '-hint'} />
                <div className="space-y-1">
                  <Label htmlFor={id + value}>{label}</Label>
                  <p id={id + value + '-hint'} className="text-xs text-muted-foreground">{hint}</p>
                </div>
              </div>
            ))}
          </RadioGroup>
        )} />
        {errors.decision && <p role="alert" className="text-sm text-destructive">{errors.decision.message}</p>}
        <div className="space-y-2">
          <Label htmlFor={id + 'response'}>Phản hồi (không bắt buộc)</Label>
          <Textarea id={id + 'response'} rows={2} aria-invalid={!!errors.response} {...register('response')} />
          {errors.response && <p role="alert" className="text-sm text-destructive">{errors.response.message}</p>}
        </div>
        <p className="text-xs text-muted-foreground">Gửi rồi thì không đổi lại được.</p>
        <Button type="submit" size="sm" disabled={busy}>{busy ? 'Đang gửi…' : 'Gửi quyết định'}</Button>
      </form>
    </WarningItem>
  )
}
