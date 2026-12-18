import { useState } from 'react'
import { Link } from 'react-router'
import { toast } from 'sonner'
import { EmailStep } from '@/components/features/auth/email-step'
import { OtpStep } from '@/components/features/auth/otp-step'
import { RegisterDetailsForm, type RegisterDetails } from '@/components/features/auth/register-details-form'
import { authApi } from '@/lib/api/auth'
import { ApiError } from '@/lib/api/errors'
import { register } from '@/lib/auth/session-actions'

// SCR-02 Đăng ký và nhập OTP (UC-AUTH-01). Gửi và kiểm OTP gọi thẳng REST; bước tạo tài khoản đi qua main vì
// response có refresh token (C08). Tạo xong thì phiên chuyển authenticated, guard mở SCR-05.

type Step =
  | { name: 'email'; email: string; notice?: string }
  | { name: 'otp'; email: string; resendAfterSeconds: number }
  | { name: 'details'; email: string; verificationToken: string }

const STEP_TITLES: Record<Step['name'], string> = {
  email: 'Bước 1/3: Xác minh email',
  otp: 'Bước 2/3: Nhập mã',
  details: 'Bước 3/3: Thông tin tài khoản',
}

export function RegisterPage() {
  const [step, setStep] = useState<Step>({ name: 'email', email: '' })

  async function sendCode(email: string) {
    const sent = await authApi.requestRegisterOtp(email)
    setStep({ name: 'otp', email, resendAfterSeconds: sent.resendAfterSeconds })
  }

  async function createAccount(email: string, verificationToken: string, details: RegisterDetails) {
    try {
      const { warning } = await register({ verificationToken, ...details })
      if (warning) toast.warning(warning)
    } catch (error) {
      // E5: token hết hạn thì quay về bước 1.
      if (error instanceof ApiError && error.code === 'VERIFICATION_EXPIRED') {
        setStep({ name: 'email', email, notice: error.message })
        return
      }
      throw error
    }
  }

  return (
    <div className="space-y-6 rounded-lg border bg-card p-6 shadow-sm">
      <div className="space-y-1">
        <h1 className="text-xl font-semibold tracking-tight">Tạo tài khoản</h1>
        <p className="text-sm text-muted-foreground">{STEP_TITLES[step.name]}</p>
      </div>

      {step.name === 'email' && (
        <>
          {step.notice && <p role="status" className="text-sm text-destructive">{step.notice}</p>}
          <EmailStep
            defaultEmail={step.email}
            onSubmit={sendCode}
            errorAction={(code) =>
              // E1: gợi ý đăng nhập khi email đã có tài khoản.
              code === 'EMAIL_ALREADY_REGISTERED' && (
                <div className="flex gap-4 text-sm">
                  <Link to="/login" className="underline">Đăng nhập bằng email này</Link>
                  <Link to="/forgot-password" className="underline">Quên mật khẩu</Link>
                </div>
              )
            }
          />
        </>
      )}

      {step.name === 'otp' && (
        <OtpStep
          key={step.email}
          email={step.email}
          resendAfterSeconds={step.resendAfterSeconds}
          onVerify={async (otp) => {
            const { verificationToken } = await authApi.verifyRegisterOtp(step.email, otp)
            setStep({ name: 'details', email: step.email, verificationToken })
          }}
          onResend={async () => (await authApi.requestRegisterOtp(step.email)).resendAfterSeconds}
          onChangeEmail={() => setStep({ name: 'email', email: step.email })}
        />
      )}

      {step.name === 'details' && (
        <>
          <p className="text-sm text-muted-foreground">
            Email đã xác minh: <span className="font-medium text-foreground">{step.email}</span>
          </p>
          <RegisterDetailsForm onSubmit={(details) => createAccount(step.email, step.verificationToken, details)} />
        </>
      )}

      <p className="text-center text-sm text-muted-foreground">
        Đã có tài khoản? <Link to="/login" className="text-foreground underline">Đăng nhập</Link>
      </p>
    </div>
  )
}
