import { useQueryClient } from '@tanstack/react-query'
import { CirclePause, Eye, EyeOff } from 'lucide-react'
import { useEffect } from 'react'
import { Link } from 'react-router'
import { toast } from 'sonner'
import { focusKeys } from '@/lib/api/focus'
import { MONITOR_STATUS_LABELS } from '@/lib/focus/labels'
import { focusMonitor, onWarningSaved } from '@/lib/focus/monitor'
import { useStore } from '@/lib/store'

/**
 * Chỉ báo ở đầu trang (FE-5): giám sát chạy cả khi người dùng đang ở màn hình khác, nên họ luôn thấy. Bấm vào thì về
 * SCR-11. Đặt một lần trong AppLayout, cũng là chỗ báo "Cảnh báo đã được ghi nhận" (UC-FOCUS-04 bước 6).
 */
export function MonitorIndicator() {
  const queryClient = useQueryClient()
  const { status, meetingId } = useStore(focusMonitor.state)

  useEffect(
    () =>
      onWarningSaved(({ type, meetingId: savedIn }) => {
        void queryClient.invalidateQueries({ queryKey: focusKeys.myMeeting(savedIn) })
        if (type === 'RECORDED') toast.warning('Cảnh báo đã được ghi nhận vào báo cáo cuộc họp')
      }),
    [queryClient],
  )

  if (!meetingId || status === 'off') return null
  const Icon = status === 'active' ? Eye : status.endsWith('paused') ? CirclePause : EyeOff
  return (
    <Link
      to={`/meetings/${encodeURIComponent(meetingId)}/live`}
      className="flex items-center gap-2 rounded-full border bg-muted px-3 py-1 text-sm font-medium"
    >
      <Icon className="size-4" aria-hidden />
      {MONITOR_STATUS_LABELS[status]}
    </Link>
  )
}
