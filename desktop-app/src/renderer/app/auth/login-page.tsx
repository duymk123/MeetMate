import { Link } from 'react-router'
import { LoginForm } from '@/components/features/auth/login-form'

/** SCR-01 Đăng nhập (UC-AUTH-02). */
export function LoginPage() {
  return (
    <div className="space-y-6 rounded-lg border bg-card p-7">
      <h1 className="text-2xl font-semibold">Đăng nhập</h1>
      <LoginForm />
      <p className="text-center text-sm">
        <Link to="/forgot-password" className="text-muted-foreground underline">Quên mật khẩu?</Link>
      </p>
      <p className="text-center text-sm text-muted-foreground">
        Chưa có tài khoản? <Link to="/register" className="text-foreground underline">Tạo tài khoản</Link>
      </p>
    </div>
  )
}
