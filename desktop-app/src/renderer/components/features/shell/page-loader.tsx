import { Skeleton } from '@/components/ui/skeleton'

/** Màn hình chờ khi phiên đăng nhập chưa rõ. */
export function PageLoader() {
  return (
    <div role="status" aria-label="Đang tải" className="flex min-h-screen items-center justify-center">
      <Skeleton className="h-8 w-48" />
    </div>
  )
}
