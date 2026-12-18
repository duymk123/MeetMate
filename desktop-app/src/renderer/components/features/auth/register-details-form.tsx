import { zodResolver } from '@hookform/resolvers/zod'
import { useForm } from 'react-hook-form'
import { z } from 'zod'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { ApiError } from '@/lib/api/errors'
import { PASSWORD_HINT, PASSWORD_MAX, passwordProblem } from '@/lib/auth/password-policy'

// Bước cuối của SCR-02 (UC-AUTH-01 bước 6): họ tên, tên hiển thị, mật khẩu theo V02.

const schema = z
  .object({
    fullName: z.string().trim().min(2, 'Họ tên cần từ 2 đến 100 ký tự.').max(100, 'Họ tên cần từ 2 đến 100 ký tự.'),
    displayName: z
      .string()
      .trim()
      .refine((value) => value === '' || (value.length >= 2 && value.length <= 50), 'Tên hiển thị cần từ 2 đến 50 ký tự.'),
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

export interface RegisterDetails {
  fullName: string
  /** Không có khi người dùng để trống: auth-service lấy họ tên. */
  displayName?: string
  password: string
}

interface RegisterDetailsFormProps {
  /** Tạo tài khoản; ném ApiError thì hiện câu báo theo `code`. */
  onSubmit(details: RegisterDetails): Promise<void>
}

export function RegisterDetailsForm({ onSubmit }: RegisterDetailsFormProps) {
  const {
    register,
    handleSubmit,
    setError,
    formState: { errors, isSubmitting },
  } = useForm<Values>({
    resolver: zodResolver(schema),
    defaultValues: { fullName: '', displayName: '', password: '', confirmPassword: '' },
  })

  async function submit(values: Values) {
    try {
      await onSubmit({
        fullName: values.fullName,
        displayName: values.displayName || undefined,
        password: values.password,
      })
    } catch (error) {
      const message = error instanceof Error ? error.message : 'Không tạo được tài khoản.'
      if (error instanceof ApiError && error.code === 'WEAK_PASSWORD') setError('password', { message })
      else setError('root', { message })
    }
  }

  return (
    <form noValidate onSubmit={(event) => void handleSubmit(submit)(event)} className="space-y-4">
      <div className="space-y-2">
        <Label htmlFor="register-full-name">Họ tên</Label>
        <Input id="register-full-name" autoComplete="name" autoFocus maxLength={100}
          aria-invalid={!!errors.fullName} {...register('fullName')} />
        {errors.fullName && <p role="alert" className="text-sm text-destructive">{errors.fullName.message}</p>}
      </div>
      <div className="space-y-2">
        <Label htmlFor="register-display-name">Tên hiển thị (không bắt buộc)</Label>
        <Input id="register-display-name" autoComplete="nickname" maxLength={50} aria-describedby="register-display-name-hint"
          aria-invalid={!!errors.displayName} {...register('displayName')} />
        <p id="register-display-name-hint" className="text-xs text-muted-foreground">
          Để trống thì dùng họ tên. AI dùng tên này để nhận ra bạn khi nói và khi được giao việc.
        </p>
        {errors.displayName && <p role="alert" className="text-sm text-destructive">{errors.displayName.message}</p>}
      </div>
      <div className="space-y-2">
        <Label htmlFor="register-password">Mật khẩu</Label>
        <Input id="register-password" type="password" autoComplete="new-password" maxLength={PASSWORD_MAX}
          aria-describedby="register-password-hint" aria-invalid={!!errors.password} {...register('password')} />
        <p id="register-password-hint" className="text-xs text-muted-foreground">{PASSWORD_HINT}</p>
        {errors.password && <p role="alert" className="text-sm text-destructive">{errors.password.message}</p>}
      </div>
      <div className="space-y-2">
        <Label htmlFor="register-confirm-password">Nhập lại mật khẩu</Label>
        <Input id="register-confirm-password" type="password" autoComplete="new-password" maxLength={PASSWORD_MAX}
          aria-invalid={!!errors.confirmPassword} {...register('confirmPassword')} />
        {errors.confirmPassword && (
          <p role="alert" className="text-sm text-destructive">{errors.confirmPassword.message}</p>
        )}
      </div>
      {errors.root && <p role="alert" className="text-sm text-destructive">{errors.root.message}</p>}
      <Button type="submit" className="w-full" disabled={isSubmitting}>
        {isSubmitting ? 'Đang tạo tài khoản…' : 'Tạo tài khoản'}
      </Button>
    </form>
  )
}
