import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useEffect } from 'react'
import { FocusNudges } from '@/components/features/focus/focus-nudges'
import { LiveFocusCount } from '@/components/features/focus/live-focus-count'
import { MyWarningsPanel } from '@/components/features/focus/my-warnings-panel'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/skeleton'
import { useAction, useSession } from '@/hooks/use-api'
import { focusApi, focusKeys, type MonitoredMeeting } from '@/lib/api/focus'
import { CAMERA_PROBLEM_LABELS, MONITOR_STATUS_LABELS, SIGNAL_LABELS } from '@/lib/focus/labels'
import { focusMonitor } from '@/lib/focus/monitor'
import { realtime } from '@/lib/realtime/connection'
import { meetingStateTopic, parseMeetingState } from '@/lib/realtime/meeting-state'
import { useStore } from '@/lib/store'

function notMonitoredReason({ status, myStatus }: MonitoredMeeting): string {
  if (status === 'ENDED' || status === 'CANCELLED') return 'Cuộc họp đã kết thúc, giám sát đã dừng.'
  if (myStatus !== 'JOINED') return 'Bạn chưa vào phòng họp này nên chưa được giám sát.'
  return 'Giám sát chưa chạy cho bạn trong cuộc họp này.'
}

/** Trạng thái giám sát của chính người dùng: tín hiệu đang bật, nút tạm dừng (UC-FOCUS-02 bước 8, A1, FE-5). */
function MonitorStatus({ meeting }: { meeting: MonitoredMeeting }) {
  const state = useStore(focusMonitor.state)
  const { busy, run } = useAction()
  const camera = useAction()
  if (state.status === 'off' || state.meetingId !== meeting.meetingId) {
    return <p className="text-sm text-muted-foreground">{notMonitoredReason(meeting)}</p>
  }
  const paused = state.status === 'self-paused'
  return (
    <div className="space-y-3">
      <p role="status" className="font-medium">{MONITOR_STATUS_LABELS[state.status]}</p>
      {state.error && (
        <div role="alert" className="space-y-2 text-sm">
          <p>{state.error} Ứng dụng đang tự thử lại.</p>
          <Button size="sm" variant="outline" onClick={() => focusMonitor.retry()}>Thử lại</Button>
        </div>
      )}
      {state.signals.length > 0 && (
        <ul aria-label="Tín hiệu đang bật" className="flex flex-wrap gap-2">
          {state.signals.map((signal) => <li key={signal}><Badge variant="secondary">{SIGNAL_LABELS[signal]}</Badge></li>)}
        </ul>
      )}
      {state.status === 'active' && state.unavailable.length > 0 && (
        <p className="text-sm text-muted-foreground">
          Máy này không đọc được: {state.unavailable.map((signal) => SIGNAL_LABELS[signal].toLowerCase()).join(', ')}.
        </p>
      )}
      {state.cameraProblem && (
        <div role="alert" className="space-y-2 text-sm">
          <p>{CAMERA_PROBLEM_LABELS[state.cameraProblem]}</p>
          <Button
            size="sm"
            variant="outline"
            disabled={camera.busy}
            onClick={() => void camera.run(() => focusMonitor.retryCamera())}
          >
            Thử lại camera
          </Button>
        </div>
      )}
      {(paused || state.status === 'active') && (
        <Button
          size="sm"
          variant="outline"
          disabled={busy}
          onClick={() => void run(() => (paused ? focusMonitor.resume() : focusMonitor.pause()))}
        >
          {paused ? 'Tiếp tục giám sát' : 'Tạm dừng giám sát'}
        </Button>
      )}
      <p className="text-xs text-muted-foreground">
        {state.camera && 'Hình camera chỉ được xử lý trên máy bạn rồi bỏ ngay, không lưu và không gửi đi. '}
        Tên cửa sổ và nội dung màn hình không rời máy bạn. Chủ trì chỉ thấy số người trong lúc họp.
      </p>
    </div>
  )
}

function MonitoredRoom({ meeting }: { meeting: MonitoredMeeting }) {
  const { meetingId, focusPolicy, myRole, status } = meeting
  if (!focusPolicy.enabled) {
    return <p className="text-sm text-muted-foreground">Cuộc họp này không bật giám sát tập trung.</p>
  }
  return (
    <>
      <FocusNudges onListening={() => focusMonitor.confirmListening()} />
      <MonitorStatus meeting={meeting} />
      {myRole === 'HOST' && (status === 'LIVE' || status === 'PAUSED') && <LiveFocusCount meetingId={meetingId} />}
      <MyWarningsPanel meetingId={meetingId} />
    </>
  )
}

/**
 * Phần giám sát tập trung của phòng họp SCR-11 (UC-FOCUS-02, 03, 04, UC-FOCUS-06 A2). Mở màn hình này khi đã vào phòng
 * thì giám sát bắt đầu; rời màn hình thì giám sát vẫn chạy (lib/focus/monitor.ts).
 */
export function LiveFocusPanel({ meetingId }: { meetingId: string }) {
  const queryClient = useQueryClient()
  const userId = useSession().user?.userId
  const meeting = useQuery({ queryKey: focusKeys.meeting(meetingId), queryFn: () => focusApi.meeting(meetingId) })

  useEffect(() => {
    if (meeting.data) focusMonitor.enter(meeting.data)
  }, [meeting.data])

  // Bộ giám sát tự nghe trạng thái cuộc họp nó đang theo. Ở đây để biết lúc người dùng vào phòng, cuộc họp bắt đầu.
  useEffect(() => {
    const refresh = (): void => void queryClient.invalidateQueries({ queryKey: focusKeys.meeting(meetingId) })
    const onMessage = (payload: unknown): void => {
      const message = parseMeetingState(payload, meetingId)
      if (!message) return
      const mine = message.kind.startsWith('PARTICIPANT_') && message.userId === userId
      if (mine || message.kind === 'STATUS_CHANGED' || message.kind === 'POLICY_UPDATED') refresh()
    }
    return realtime.subscribe(meetingStateTopic(meetingId), onMessage, { onResync: refresh })
  }, [meetingId, queryClient, userId])

  return (
    <section aria-labelledby="live-focus-heading" className="space-y-4">
      <h2 id="live-focus-heading" className="text-lg font-semibold">Giám sát tập trung</h2>
      {meeting.isPending && <Skeleton aria-label="Đang tải giám sát tập trung" className="h-20" />}
      {meeting.isError && (
        <div role="alert" className="space-y-2">
          <p>{meeting.error.message}</p>
          <Button size="sm" onClick={() => void meeting.refetch()}>Thử lại</Button>
        </div>
      )}
      {meeting.isSuccess && <MonitoredRoom meeting={meeting.data} />}
    </section>
  )
}
