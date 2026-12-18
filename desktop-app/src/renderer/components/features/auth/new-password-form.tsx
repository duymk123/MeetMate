import { zodResolver } from '@hookform/resolvers/zod'
import { useForm } from 'react-hook-form'
import { z } from 'zod'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { ApiError } from '@/lib/api/errors'
import { PASSWORD_HINT, PASSWORD_MAX, passwordProblem } from '@/lib/auth/password-policy'

// Bước đặt mật khẩu mới của SCR-03 (UC-AUTH-04 bước 5): nhập hai lần, theo V02.

const schema = z
  .object({
    password: z.string().superRefine((value, context) => {
      const problem = passwordProblem(value)
      if (problem) context.addIssue({ code: 'custom', message: problem })
    }),
    confirmPassword: z.string(),
  })
  .refine((values) => values.password === values.confirmPassword, {
    path: ['confirmPassword'],
    message: 'Hai mật khẩu không khớp.',
  })
type Values = z.infer<typeof schema>

interface NewPasswordFormProps {
  /** Đặt mật khẩu; ném ApiError thì hiện câu báo theo `code`. */
  onSubmit(password: string): Promise<void>
}

export function NewPasswordForm({ onSubmit }: NewPasswordFormProps) {
  const {
    register,
    handleSubmit,
    setError,
    formState: { errors, isSubmitting },
  } = useForm<Values>({ resolver: zodResolver(schema), defaultValues: { password: '', confirmPassword: '' } })

  async function submit(values: Values) {
    try {
      await onSubmit(values.password)
    } catch (error) {
      const message = error instanceof Error ? error.message : 'Không đặt được mật khẩu.'
      if (error instanceof ApiError && error.code === 'WEAK_PASSWORD') setError('password', { message })
      else setError('root', { message })
    }
  }

  return (
    <form noValidate onSubmit={(event) => void handleSubmit(submit)(event)} className="space-y-4">
      <div className="space-y-2">
        <Label htmlFor="new-password">Mật khẩu mới</Label>
        <Input id="new-password" type="password" autoComplete="new-password" autoFocus maxLength={PASSWORD_MAX}
          aria-describedby="new-password-hint" aria-invalid={!!errors.password} {...register('password')} />
        <p id="new-password-hint" className="text-xs text-muted-foreground">{PASSWORD_HINT}</p>
        {errors.password && <p role="alert" className="text-sm text-destructive">{errors.password.message}</p>}
      </div>
      <div className="space-y-2">
        <Label htmlFor="new-password-confirm">Nhập lại mật khẩu mới</Label>
        <Input id="new-password-confirm" type="password" autoComplete="new-password" maxLength={PASSWORD_MAX}
          aria-invalid={!!errors.confirmPassword} {...register('confirmPassword')} />
        {errors.confirmPassword && (
          <p role="alert" className="text-sm text-destructive">{errors.confirmPassword.message}</p>
        )}
      </div>
      {errors.root && <p role="alert" className="text-sm text-destructive">{errors.root.message}</p>}
      <Button type="submit" className="w-full" disabled={isSubmitting}>
        {isSubmitting ? 'Đang đặt mật khẩu…' : 'Đặt mật khẩu mới'}
      </Button>
    </form>
  )
}
