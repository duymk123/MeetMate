import { Link } from 'react-router'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'

/** Đường dẫn không khớp route nào, ví dụ màn hình chưa có trong khung. */
export function NotFoundPage() {
  return (
    <div className="flex min-h-screen items-center justify-center p-6">
      <Card className="w-full max-w-md">
        <CardHeader>
          <CardTitle>Không tìm thấy màn hình</CardTitle>
          <CardDescription>Màn hình bạn mở không có hoặc chưa được làm.</CardDescription>
        </CardHeader>
        <CardContent>
          <Button asChild>
            <Link to="/">Về trang chính</Link>
          </Button>
        </CardContent>
      </Card>
    </div>
  )
}
