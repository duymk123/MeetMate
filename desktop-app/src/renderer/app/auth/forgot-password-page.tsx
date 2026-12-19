import { useState } from 'react'
import { Link, useNavigate } from 'react-router'
import { toast } from 'sonner'
import { EmailStep } from '@/components/features/auth/email-step'
import { NewPasswordForm } from '@/components/features/auth/new-password-form'
import { OtpStep } from '@/components/features/auth/otp-step'
import { authApi } from '@/lib/api/auth'
import { ApiError } from '@/lib/api/errors'

// SCR-03 Quên mật khẩu (UC-AUTH-04). Không cần token, renderer gọi thẳng REST. auth-service luôn trả thành công ở
// bước gửi mã (BR-AUTH-05), nên màn hình không nói email có tài khoản hay không.

type Step =
  | { name: 'email'; email: string; notice?: string }
  | { name: 'otp'; email: string; resendAfterSeconds: number }
  | { name: 'password'; email: string; resetToken: string }

const STEP_TITLES: Record<Step['name'], string> = {
  email: 'Bước 1/3: Nhập email của tài khoản',
  otp: 'Bước 2/3: Nhập mã',
  password: 'Bước 3/3: Đặt mật khẩu mới',
}

export function ForgotPasswordPage() {
  const navigate = useNavigate()
  const [step, setStep] = useState<Step>({ name: 'email', email: '' })

  async function sendCode(email: string) {
    const sent = await authApi.requestPasswordResetOtp(email)
    setStep({ name: 'otp', email, resendAfterSeconds: sent.resendAfterSeconds })
  }

  async function savePassword(email: string, resetToken: string, password: string) {
    try {
      await authApi.resetPassword(resetToken, password)
    } catch (error) {
      // E3: token hết hạn thì quay về bước 1.
      if (error instanceof ApiError && error.code === 'VERIFICATION_EXPIRED') {
        setStep({ name: 'email', email, notice: 'Phiên đặt lại mật khẩu đã hết hạn. Vui lòng gửi mã mới.' })
        return
      }
      throw error
    }
    // Bước 7: mọi phiên cũ đã bị thu hồi, đăng nhập lại bằng mật khẩu mới.
    toast.success('Đã đặt mật khẩu mới. Hãy đăng nhập lại.')
    void navigate('/login', { replace: true })
  }

  return (
    <div className="space-y-6 rounded-lg border bg-card p-6 shadow-sm">
      <div className="space-y-1">
        <h1 className="text-xl font-semibold tracking-tight">Quên mật khẩu</h1>
        <p className="text-sm text-muted-foreground">{STEP_TITLES[step.name]}</p>
      </div>

      {step.name === 'email' && (
        <>
          {step.notice && <p role="status" className="text-sm text-destructive">{step.notice}</p>}
          <EmailStep defaultEmail={step.email} onSubmit={sendCode} />
        </>
      )}

      {step.name === 'otp' && (
        <OtpStep
          key={step.email}
          email={step.email}
          notice={
            <>
              Nếu <span className="font-medium text-foreground">{step.email}</span> có tài khoản MeetMate, mã 6 chữ số
              đã được gửi tới email này. Mã có hiệu lực 5 phút.
            </>
          }
          resendAfterSeconds={step.resendAfterSeconds}
          onVerify={async (otp) => {
            const { resetToken } = await authApi.verifyPasswordResetOtp(step.email, otp)
            setStep({ name: 'password', email: step.email, resetToken })
          }}
          onResend={async () => (await authApi.requestPasswordResetOtp(step.email)).resendAfterSeconds}
          onChangeEmail={() => setStep({ name: 'email', email: step.email })}
        />
      )}

      {step.name === 'password' && (
        <NewPasswordForm onSubmit={(password) => savePassword(step.email, step.resetToken, password)} />
      )}

      <p className="text-center text-sm text-muted-foreground">
        Nhớ ra mật khẩu? <Link to="/login" className="text-foreground underline">Đăng nhập</Link>
      </p>
    </div>
  )
}
