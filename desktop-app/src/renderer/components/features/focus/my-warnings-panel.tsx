import { useQuery } from '@tanstack/react-query'
import { MyWarningList } from '@/components/features/focus/my-warning-list'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/skeleton'
import { ApiError } from '@/lib/api/errors'
import { focusApi, focusKeys } from '@/lib/api/focus'

/** Mục "Cảnh báo của tôi" của phòng họp SCR-11 (UC-FOCUS-06 A2). Chỉ hiện cảnh báo của chính người dùng. */
export function MyWarningsPanel({ meetingId }: { meetingId: string }) {
  const detail = useQuery({ queryKey: focusKeys.myMeeting(meetingId), queryFn: () => focusApi.myMeeting(meetingId) })
  // Phiên giám sát chưa mở thì focus-service chưa có dữ liệu của người này.
  const notMonitoredYet = detail.error instanceof ApiError && detail.error.code === 'NOT_FOUND'
  return (
    <section aria-label="Cảnh báo của tôi" className="space-y-3">
      <h2 className="font-semibold">Cảnh báo của tôi</h2>
      {detail.isPending && <Skeleton aria-label="Đang tải cảnh báo" className="h-20" />}
      {notMonitoredYet && <p className="text-sm text-muted-foreground">Bạn không có cảnh báo nào trong cuộc họp này.</p>}
      {detail.isError && !notMonitoredYet && (
        <div role="alert" className="space-y-2">
          <p>{detail.error.message}</p>
          <Button size="sm" onClick={() => void detail.refetch()}>Thử lại</Button>
        </div>
      )}
      {detail.isSuccess && <MyWarningList detail={detail.data} />}
    </section>
  )
}
