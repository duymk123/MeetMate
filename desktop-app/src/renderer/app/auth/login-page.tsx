import { ScreenPlaceholder } from '@/components/features/shell/screen-placeholder'
import { Button } from '@/components/ui/button'
import { DEV_USERS } from '@/lib/auth/dev-users'
import { session } from '@/lib/auth/session'

/** SCR-01 giữ chỗ. Minh thay bằng màn hình đăng nhập thật ở UC-AUTH-02. */
export function LoginPage() {
  return (
    <ScreenPlaceholder screen="SCR-01" title="Đăng nhập" useCases="UC-AUTH-02" owner="Minh">
      {import.meta.env.DEV && (
        <div className="space-y-3">
          <p>
            Bản dev: vào khung bằng tài khoản giả để dựng màn hình khi auth-service chưa chạy. Nút này không có trong
            bản build.
          </p>
          <div className="flex gap-2">
            <Button onClick={() => session.setAuthenticated(DEV_USERS.user)}>Vào như USER</Button>
            <Button variant="outline" onClick={() => session.setAuthenticated(DEV_USERS.admin)}>
              Vào như ADMIN
            </Button>
          </div>
        </div>
      )}
    </ScreenPlaceholder>
  )
}
