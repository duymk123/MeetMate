import { useQuery } from '@tanstack/react-query'
import { MyWarningList } from '@/components/features/focus/my-warning-list'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/skeleton'
import { focusApi, focusKeys } from '@/lib/api/focus'

/** Mục "Cảnh báo của tôi" của phòng họp SCR-11 (UC-FOCUS-06 A2). Chỉ hiện cảnh báo của chính người dùng. */
export function MyWarningsPanel({ meetingId }: { meetingId: string }) {
  const detail = useQuery({ queryKey: focusKeys.myMeeting(meetingId), queryFn: () => focusApi.myMeeting(meetingId) })
  return (
    <section aria-label="Cảnh báo của tôi" className="space-y-3">
      <h2 className="text-lg font-semibold">Cảnh báo của tôi</h2>
      {detail.isPending && <Skeleton aria-label="Đang tải cảnh báo" className="h-20" />}
      {detail.isError && (
        <div role="alert" className="space-y-2">
          <p>{detail.error.message}</p>
          <Button size="sm" onClick={() => void detail.refetch()}>Thử lại</Button>
        </div>
      )}
      {detail.isSuccess && <MyWarningList detail={detail.data} />}
    </section>
  )
}
