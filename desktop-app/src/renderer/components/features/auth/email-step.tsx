import { zodResolver } from '@hookform/resolvers/zod'
import { useState, type ReactNode } from 'react'
import { useForm } from 'react-hook-form'
import { z } from 'zod'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { ApiError } from '@/lib/api/errors'

// Bước nhập email của SCR-02 (UC-AUTH-01 bước 1) và SCR-03 (UC-AUTH-04 bước 1).

const schema = z.object({
  email: z.string().trim().min(1, 'Nhập email.').pipe(z.email('Email không đúng định dạng.').max(254)),
})
type Values = z.infer<typeof schema>

interface EmailStepProps {
  defaultEmail?: string
  /** Gửi mã; ném ApiError thì hiện câu báo theo `code`. */
  onSubmit(email: string): Promise<void>
  /** Nội dung thêm dưới câu báo lỗi, theo `code`. */
  errorAction?(code: string): ReactNode
}

export function EmailStep({ defaultEmail = '', onSubmit, errorAction }: EmailStepProps) {
  const [errorCode, setErrorCode] = useState<string | null>(null)
  const {
    register,
    handleSubmit,
    setError,
    formState: { errors, isSubmitting },
  } = useForm<Values>({ resolver: zodResolver(schema), defaultValues: { email: defaultEmail } })

  async function submit(values: Values) {
    setErrorCode(null)
    try {
      await onSubmit(values.email)
    } catch (error) {
      setErrorCode(error instanceof ApiError ? error.code : null)
      setError('root', { message: error instanceof Error ? error.message : 'Không gửi được mã.' })
    }
  }

  return (
    <form noValidate onSubmit={(event) => void handleSubmit(submit)(event)} className="space-y-4">
      <div className="space-y-2">
        <Label htmlFor="otp-email">Email</Label>
        <Input id="otp-email" type="email" autoComplete="email" autoFocus maxLength={254}
          aria-invalid={!!errors.email} {...register('email')} />
        {errors.email && <p role="alert" className="text-sm text-destructive">{errors.email.message}</p>}
      </div>
      {errors.root && (
        <div className="space-y-2">
          <p role="alert" className="text-sm text-destructive">{errors.root.message}</p>
          {errorCode && errorAction?.(errorCode)}
        </div>
      )}
      <Button type="submit" className="w-full" disabled={isSubmitting}>
        {isSubmitting ? 'Đang gửi mã…' : 'Gửi mã'}
      </Button>
    </form>
  )
}
