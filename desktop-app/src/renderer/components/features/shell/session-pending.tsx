import { Button } from '@/components/ui/button'
import { bootstrapSession } from '@/lib/auth/session-actions'
import { PageLoader } from './page-loader'

/** Phiên đăng nhập chưa rõ. Mở app lúc mất mạng thì báo lỗi và cho thử lại, không đẩy về SCR-01. */
export function SessionPending({ error }: { error: string | null }) {
  if (!error) return <PageLoader />
  return (
    <div role="alert" className="flex min-h-screen flex-col items-center justify-center gap-4 p-6 text-center">
      <p className="text-sm text-muted-foreground">{error}</p>
      <Button onClick={() => void bootstrapSession()}>Thử lại</Button>
    </div>
  )
}
