import { Outlet } from 'react-router'

/** Khung của màn hình khách: SCR-01 đăng nhập, SCR-02 đăng ký, SCR-03 quên mật khẩu. */
export function AuthLayout() {
  return (
    <main className="flex min-h-screen items-center justify-center bg-muted p-6">
      <div className="w-full max-w-md space-y-6">
        <div className="text-center">
          <p className="text-2xl font-semibold tracking-tight">MeetMate</p>
          <p className="text-sm text-muted-foreground">Trợ lý họp nhóm</p>
        </div>
        <Outlet />
      </div>
    </main>
  )
}
