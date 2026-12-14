import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { useEffect, useState, type ReactNode } from 'react'
import { Toaster } from 'sonner'
import { session } from '@/lib/auth/session'

// Lỗi 4xx là lỗi của request, gửi lại không đổi kết quả. NEN-DESK-02 thay bằng kiểm `ApiError`.
function isClientError(error: unknown): boolean {
  const status = typeof error === 'object' && error !== null && 'status' in error ? error.status : undefined
  return typeof status === 'number' && status >= 400 && status < 500
}

// Cấu hình theo mục 17.3 COMMON-ARCHITECTURE. Cache chỉ ở bộ nhớ (mục "Lưu trên máy" của desktop.md).
function makeQueryClient(): QueryClient {
  return new QueryClient({
    defaultOptions: {
      queries: {
        staleTime: 10_000,
        refetchOnWindowFocus: false,
        retry: (count, error) => count < 1 && !isClientError(error),
      },
    },
  })
}

export function Providers({ children }: { children: ReactNode }) {
  const [queryClient] = useState(makeQueryClient)

  // Về trạng thái chưa đăng nhập thì xóa cache, để tài khoản sau không thấy dữ liệu của tài khoản trước.
  useEffect(
    () =>
      session.subscribe(() => {
        if (session.get().status === 'anonymous') queryClient.clear()
      }),
    [queryClient],
  )

  return (
    <QueryClientProvider client={queryClient}>
      {children}
      <Toaster richColors closeButton position="top-right" />
    </QueryClientProvider>
  )
}
