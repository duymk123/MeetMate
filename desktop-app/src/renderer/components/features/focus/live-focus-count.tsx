import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useEffect } from 'react'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/skeleton'
import { ApiError } from '@/lib/api/errors'
import { focusApi, focusKeys, liveStatusSchema, type LiveStatus } from '@/lib/api/focus'
import { realtime } from '@/lib/realtime/connection'

/** focus-service trả 404 trong vài giây đầu, khi chưa nhận sự kiện cuộc họp bắt đầu. */
const STARTING_RETRIES = 5

/** Số người mất tập trung, chỉ đặt cho chủ trì (UC-FOCUS-04 bước 5). Chỉ có số, không có tên (BR-FOCUS-03). */
export function LiveFocusCount({ meetingId }: { meetingId: string }) {
  const queryClient = useQueryClient()
  const status = useQuery({
    queryKey: focusKeys.liveStatus(meetingId),
    queryFn: () => focusApi.liveStatus(meetingId),
    retry: (count, error) => count < (error instanceof ApiError && error.code === 'NOT_FOUND' ? STARTING_RETRIES : 1),
    retryDelay: 3_000,
  })

  useEffect(() => {
    const queryKey = focusKeys.liveStatus(meetingId)
    const refresh = (): void => void queryClient.invalidateQueries({ queryKey })
    return realtime.subscribe(
      `/topic/meetings/${meetingId}/focus`,
      (payload) => {
        const parsed = liveStatusSchema.safeParse(payload)
        if (!parsed.success || parsed.data.meetingId !== meetingId) return
        // Message có thể tới trễ hơn lần tải REST vừa xong.
        queryClient.setQueryData<LiveStatus>(queryKey, (current) =>
          current && Date.parse(current.updatedAt) > Date.parse(parsed.data.updatedAt) ? current : parsed.data,
        )
      },
      { onResync: refresh, onError: refresh },
    )
  }, [meetingId, queryClient])

  return (
    <section aria-label="Số người mất tập trung" className="rounded-md bg-muted/70 p-3 text-sm font-medium">
      {status.isPending && <Skeleton aria-label="Đang tải số người mất tập trung" className="h-5" />}
      {status.isError && (
        <div role="alert" className="space-y-2">
          <p>{status.error.message}</p>
          <Button size="sm" variant="outline" onClick={() => void status.refetch()}>Thử lại</Button>
        </div>
      )}
      {status.isSuccess && (
        <p aria-live="polite">
          {status.data.monitoredCount === 0 && status.data.distractedCount === 0
            ? 'Chưa có ai đang được giám sát'
            : `${status.data.distractedCount} trên ${status.data.monitoredCount} người đang mất tập trung`}
        </p>
      )}
    </section>
  )
}
