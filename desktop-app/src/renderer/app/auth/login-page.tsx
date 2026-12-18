import { Link } from 'react-router'
import { LoginForm } from '@/components/features/auth/login-form'
import { Button } from '@/components/ui/button'
import { DEV_USERS } from '@/lib/auth/dev-users'
import { session } from '@/lib/auth/session'

/** SCR-01 Đăng nhập (UC-AUTH-02). */
export function LoginPage() {
  return (
    <div className="space-y-6 rounded-lg border bg-card p-6 shadow-sm">
      <h1 className="text-xl font-semibold tracking-tight">Đăng nhập</h1>
      <LoginForm />
      <p className="text-center text-sm">
        <Link to="/forgot-password" className="text-muted-foreground underline">Quên mật khẩu?</Link>
      </p>
      <p className="text-center text-sm text-muted-foreground">
        Chưa có tài khoản? <Link to="/register" className="text-foreground underline">Tạo tài khoản</Link>
      </p>
      {import.meta.env.DEV && (
        <div className="space-y-2 border-t pt-4 text-sm text-muted-foreground">
          <p>Bản dev: vào khung bằng tài khoản giả khi auth-service chưa chạy. Nút này không có trong bản build.</p>
          <div className="flex gap-2">
            <Button size="sm" variant="outline" onClick={() => session.setAuthenticated(DEV_USERS.user)}>
              Vào như USER
            </Button>
            <Button size="sm" variant="outline" onClick={() => session.setAuthenticated(DEV_USERS.admin)}>
              Vào như ADMIN
            </Button>
          </div>
        </div>
      )}
    </div>
  )
}
