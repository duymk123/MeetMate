import { zodResolver } from '@hookform/resolvers/zod'
import { Controller, useForm } from 'react-hook-form'
import { toast } from 'sonner'
import { z } from 'zod'
import { Button } from '@/components/ui/button'
import { Checkbox } from '@/components/ui/checkbox'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { login } from '@/lib/auth/session-actions'

// SCR-01 (UC-AUTH-02). Mật khẩu chỉ đi qua IPC tới main rồi tới auth-service, không lưu ở renderer (BR-AUTH-01).

const schema = z.object({
  email: z.string().trim().min(1, 'Nhập email.').pipe(z.email('Email không đúng định dạng.').max(254)),
  password: z.string().min(1, 'Nhập mật khẩu.').max(128),
  remember: z.boolean(),
})
type Values = z.infer<typeof schema>

export function LoginForm() {
  const {
    register,
    control,
    handleSubmit,
    setError,
    formState: { errors, isSubmitting },
  } = useForm<Values>({ resolver: zodResolver(schema), defaultValues: { email: '', password: '', remember: true } })

  async function submit(values: Values) {
    try {
      // Thành công thì phiên chuyển authenticated, guard tự mở trang định vào.
      const { warning } = await login(values)
      if (warning) toast.warning(warning)
    } catch (error) {
      // E1: không nói rõ sai email hay mật khẩu; câu theo `code` ở lib/api/errors.ts.
      setError('root', { message: error instanceof Error ? error.message : 'Đăng nhập thất bại.' })
    }
  }

  return (
    <form noValidate onSubmit={(event) => void handleSubmit(submit)(event)} className="space-y-4">
      <div className="space-y-2">
        <Label htmlFor="login-email">Email</Label>
        <Input id="login-email" type="email" autoComplete="username" autoFocus maxLength={254}
          aria-invalid={!!errors.email} {...register('email')} />
        {errors.email && <p role="alert" className="text-sm text-destructive">{errors.email.message}</p>}
      </div>
      <div className="space-y-2">
        <Label htmlFor="login-password">Mật khẩu</Label>
        <Input id="login-password" type="password" autoComplete="current-password" maxLength={128}
          aria-invalid={!!errors.password} {...register('password')} />
        {errors.password && <p role="alert" className="text-sm text-destructive">{errors.password.message}</p>}
      </div>
      <Controller
        control={control}
        name="remember"
        render={({ field }) => (
          <div className="flex items-center gap-2">
            <Checkbox id="login-remember" checked={field.value} onCheckedChange={(value) => field.onChange(value === true)} />
            <Label htmlFor="login-remember" className="font-normal">Giữ đăng nhập trên máy này</Label>
          </div>
        )}
      />
      {errors.root && <p role="alert" className="text-sm text-destructive">{errors.root.message}</p>}
      <Button type="submit" className="w-full" disabled={isSubmitting}>
        {isSubmitting ? 'Đang đăng nhập…' : 'Đăng nhập'}
      </Button>
    </form>
  )
}
