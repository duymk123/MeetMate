import { zodResolver } from '@hookform/resolvers/zod'
import { useForm } from 'react-hook-form'
import { toast } from 'sonner'
import { z } from 'zod'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { authApi } from '@/lib/api/auth'
import { ApiError } from '@/lib/api/errors'
import { PASSWORD_HINT, PASSWORD_MAX, passwordProblem } from '@/lib/auth/password-policy'

// Đổi mật khẩu ở SCR-04 (UC-AUTH-05 A1). auth-service xác minh mật khẩu hiện tại, đặt mật khẩu mới và thu hồi các
// phiên khác; phiên trên máy này giữ nguyên.

const schema = z
  .object({
    currentPassword: z.string().min(1, 'Nhập mật khẩu hiện tại.').max(PASSWORD_MAX),
    newPassword: z.string().superRefine((value, context) => {
      const problem = passwordProblem(value)
      if (problem) context.addIssue({ code: 'custom', message: problem })
    }),
    confirmPassword: z.string(),
  })
  .refine((values) => values.newPassword === values.confirmPassword, {
    path: ['confirmPassword'],
    message: 'Hai mật khẩu không khớp.',
  })
type Values = z.infer<typeof schema>

export function ChangePasswordForm() {
  const {
    register,
    handleSubmit,
    setError,
    reset,
    formState: { errors, isSubmitting },
  } = useForm<Values>({
    resolver: zodResolver(schema),
    defaultValues: { currentPassword: '', newPassword: '', confirmPassword: '' },
  })

  async function submit(values: Values) {
    try {
      await authApi.changeMyPassword(values.currentPassword, values.newPassword)
      reset()
      toast.success('Đã đổi mật khẩu. Các phiên đăng nhập trên máy khác đã bị đăng xuất.')
    } catch (error) {
      const message = error instanceof Error ? error.message : 'Không đổi được mật khẩu.'
      // E3: sai mật khẩu hiện tại, hoặc mật khẩu mới yếu.
      if (error instanceof ApiError && error.code === 'INVALID_CREDENTIALS') {
        setError('currentPassword', { message: 'Mật khẩu hiện tại không đúng.' })
      } else if (error instanceof ApiError && error.code === 'WEAK_PASSWORD') {
        setError('newPassword', { message })
      } else {
        setError('root', { message })
      }
    }
  }

  return (
    <form noValidate onSubmit={(event) => void handleSubmit(submit)(event)} className="space-y-4">
      <div className="space-y-2">
        <Label htmlFor="change-current-password">Mật khẩu hiện tại</Label>
        <Input id="change-current-password" type="password" autoComplete="current-password" maxLength={PASSWORD_MAX}
          aria-invalid={!!errors.currentPassword} {...register('currentPassword')} />
        {errors.currentPassword && (
          <p role="alert" className="text-sm text-destructive">{errors.currentPassword.message}</p>
        )}
      </div>
      <div className="space-y-2">
        <Label htmlFor="change-new-password">Mật khẩu mới</Label>
        <Input id="change-new-password" type="password" autoComplete="new-password" maxLength={PASSWORD_MAX}
          aria-describedby="change-new-password-hint" aria-invalid={!!errors.newPassword} {...register('newPassword')} />
        <p id="change-new-password-hint" className="text-xs text-muted-foreground">{PASSWORD_HINT}</p>
        {errors.newPassword && <p role="alert" className="text-sm text-destructive">{errors.newPassword.message}</p>}
      </div>
      <div className="space-y-2">
        <Label htmlFor="change-confirm-password">Nhập lại mật khẩu mới</Label>
        <Input id="change-confirm-password" type="password" autoComplete="new-password" maxLength={PASSWORD_MAX}
          aria-invalid={!!errors.confirmPassword} {...register('confirmPassword')} />
        {errors.confirmPassword && (
          <p role="alert" className="text-sm text-destructive">{errors.confirmPassword.message}</p>
        )}
      </div>
      {errors.root && <p role="alert" className="text-sm text-destructive">{errors.root.message}</p>}
      <Button type="submit" disabled={isSubmitting}>
        {isSubmitting ? 'Đang đổi mật khẩu…' : 'Đổi mật khẩu'}
      </Button>
    </form>
  )
}
