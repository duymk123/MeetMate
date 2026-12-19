import { zodResolver } from '@hookform/resolvers/zod'
import { useCallback, useEffect, useState, type ReactNode } from 'react'
import { useForm } from 'react-hook-form'
import { toast } from 'sonner'
import { z } from 'zod'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { ApiError } from '@/lib/api/errors'

// Bước nhập OTP của SCR-02 (UC-AUTH-01 bước 3, 4, A1, A2) và SCR-03 (UC-AUTH-04 bước 3). OTP theo V01: 6 chữ số,
// gửi lại sau 60 giây. Đồng hồ đếm ngược lấy `resendAfterSeconds` của server.

const schema = z.object({
  otp: z.string().trim().regex(/^\d{6}$/, 'Nhập đủ 6 chữ số.'),
})
type Values = z.infer<typeof schema>

/** Sai quá số lần hoặc mã hết hạn: phải gửi mã mới, xóa ô nhập. */
const NEEDS_NEW_CODE = new Set(['OTP_ATTEMPTS_EXCEEDED', 'OTP_EXPIRED'])

interface OtpStepProps {
  email: string
  /** Câu báo đã gửi mã; mặc định nói đã gửi tới email. */
  notice?: ReactNode
  resendAfterSeconds: number
  /** Kiểm mã; ném ApiError thì hiện câu báo theo `code`. */
  onVerify(otp: string): Promise<void>
  /** Gửi lại mã, trả `resendAfterSeconds` mới. */
  onResend(): Promise<number>
  onChangeEmail(): void
}

/** Đếm ngược theo giây; `restart` đặt lại từ một số giây mới. */
function useCountdown(initialSeconds: number): [number, (seconds: number) => void] {
  const [deadline, setDeadline] = useState(() => Date.now() + initialSeconds * 1000)
  const [secondsLeft, setSecondsLeft] = useState(initialSeconds)
  const running = secondsLeft > 0
  useEffect(() => {
    if (!running) return
    const timer = setInterval(() => setSecondsLeft(Math.max(0, Math.ceil((deadline - Date.now()) / 1000))), 1_000)
    return () => clearInterval(timer)
  }, [running, deadline])
  const restart = useCallback((seconds: number) => {
    setDeadline(Date.now() + seconds * 1000)
    setSecondsLeft(seconds)
  }, [])
  return [secondsLeft, restart]
}

export function OtpStep({ email, notice, resendAfterSeconds, onVerify, onResend, onChangeEmail }: OtpStepProps) {
  const [secondsLeft, restartCountdown] = useCountdown(resendAfterSeconds)
  const [resending, setResending] = useState(false)
  const {
    register,
    handleSubmit,
    setError,
    clearErrors,
    resetField,
    formState: { errors, isSubmitting },
  } = useForm<Values>({ resolver: zodResolver(schema), defaultValues: { otp: '' } })

  async function submit(values: Values) {
    try {
      await onVerify(values.otp)
    } catch (error) {
      if (error instanceof ApiError && NEEDS_NEW_CODE.has(error.code)) resetField('otp')
      setError('root', { message: error instanceof Error ? error.message : 'Không kiểm được mã.' })
    }
  }

  async function resend() {
    setResending(true)
    clearErrors()
    try {
      // A1: mã cũ mất hiệu lực khi có mã mới.
      const wait = await onResend()
      resetField('otp')
      restartCountdown(wait)
      toast.success('Đã gửi mã mới.')
    } catch (error) {
      if (error instanceof ApiError && error.retryAfterSeconds !== undefined) {
        restartCountdown(error.retryAfterSeconds)
      }
      setError('root', { message: error instanceof Error ? error.message : 'Không gửi được mã.' })
    } finally {
      setResending(false)
    }
  }

  return (
    <form noValidate onSubmit={(event) => void handleSubmit(submit)(event)} className="space-y-4">
      <p className="text-sm text-muted-foreground">
        {notice ?? (
          <>
            Đã gửi mã 6 chữ số tới <span className="font-medium text-foreground">{email}</span>. Mã có hiệu lực 5 phút.
          </>
        )}
      </p>
      <div className="space-y-2">
        <Label htmlFor="otp-code">Mã xác minh</Label>
        <Input id="otp-code" inputMode="numeric" autoComplete="one-time-code" autoFocus maxLength={6}
          aria-invalid={!!errors.otp} {...register('otp')} />
        {errors.otp && <p role="alert" className="text-sm text-destructive">{errors.otp.message}</p>}
      </div>
      {errors.root && <p role="alert" className="text-sm text-destructive">{errors.root.message}</p>}
      <Button type="submit" className="w-full" disabled={isSubmitting}>
        {isSubmitting ? 'Đang kiểm tra…' : 'Xác nhận'}
      </Button>
      <div className="flex items-center justify-between text-sm">
        <Button type="button" variant="link" className="h-auto p-0" onClick={onChangeEmail}>
          Đổi email
        </Button>
        <Button type="button" variant="link" className="h-auto p-0" disabled={secondsLeft > 0 || resending}
          onClick={() => void resend()}>
          {secondsLeft > 0 ? `Gửi lại sau ${secondsLeft} giây` : 'Gửi lại'}
        </Button>
      </div>
    </form>
  )
}
