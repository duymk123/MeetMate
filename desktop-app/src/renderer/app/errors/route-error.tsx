import { Link, useRouteError } from 'react-router'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'

/** Màn hình khi một route ném lỗi lúc hiển thị. Chi tiết lỗi chỉ hiện ở bản dev. */
export function RouteError() {
  const error = useRouteError()
  const detail = import.meta.env.DEV && error instanceof Error ? error.message : null

  return (
    <div className="flex min-h-screen items-center justify-center p-6">
      <Card className="w-full max-w-md">
        <CardHeader>
          <CardTitle>Không mở được màn hình</CardTitle>
          <CardDescription>Đã có lỗi khi hiển thị màn hình này. Bạn thử về trang chính rồi mở lại.</CardDescription>
        </CardHeader>
        <CardContent className="space-y-4">
          {detail && <pre className="overflow-x-auto rounded-md bg-muted p-3 text-xs">{detail}</pre>}
          <Button asChild>
            <Link to="/">Về trang chính</Link>
          </Button>
        </CardContent>
      </Card>
    </div>
  )
}
