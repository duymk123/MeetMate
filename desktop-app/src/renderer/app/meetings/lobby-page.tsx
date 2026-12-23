import { useQuery, useQueryClient } from '@tanstack/react-query'
import { DoorOpen, ExternalLink } from 'lucide-react'
import { useEffect, useState } from 'react'
import { Link, Navigate, useNavigate, useParams } from 'react-router'
import { CameraPreview, CameraTest } from '@/components/features/meeting/camera-preview'
import { MicCheck } from '@/components/features/meeting/device-check'
import { MeetingStatusBadge } from '@/components/features/meeting/meeting-status-badge'
import { PageHeader, Panel } from '@/components/features/shell/page-header'
import { LoadError } from '@/components/features/shell/states'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/skeleton'
import { useAction } from '@/hooks/use-api'
import { useMeeting } from '@/hooks/use-meeting'
import { ApiError } from '@/lib/api/errors'
import { meetingKeys, meetingsApi, type LiveCaptureMode, type MeetingDetail, type MeetingTerms } from '@/lib/api/meetings'
import { formatDay, formatTime } from '@/lib/format'
import { CAPTURE_HINTS } from '@/lib/meeting/labels'
import { lostRoom, openRoom } from '@/lib/meeting/room'
import { useStore } from '@/lib/store'

/** SCR-10 Phòng chờ: đọc và đồng ý điều khoản (UC-MEET-04), thử mic và camera, vào phòng (UC-MEET-05). */
export function LobbyPage() {
  const { meetingId = '' } = useParams()
  const meeting = useMeeting(meetingId)
  const open = meeting.data && ['SCHEDULED', 'LIVE', 'PAUSED'].includes(meeting.data.status)
  const terms = useQuery({
    queryKey: meetingKeys.terms(meetingId),
    queryFn: ({ signal }) => meetingsApi.terms(meetingId, signal),
    enabled: !!open,
  })
  const path = '/meetings/' + encodeURIComponent(meetingId)
  if (meeting.isPending) return <Skeleton className="h-72" aria-label="Đang tải phòng chờ" />
  if (meeting.isError) return <LoadError error={meeting.error} onRetry={() => void meeting.refetch()} />
  if (!open) return <Navigate to={path} replace />
  const detail = meeting.data
  const agreed = terms.data?.myConsent?.termsVersion === terms.data?.termsVersion && !!terms.data
  return (
    <section className="mx-auto max-w-4xl space-y-6">
      <PageHeader title={detail.title} badges={<MeetingStatusBadge status={detail.status} />}
        back={{ to: detail.status === 'SCHEDULED' ? path : '/meetings', label: detail.status === 'SCHEDULED' ? 'Chi tiết cuộc họp' : 'Cuộc họp' }}
        description={<>{detail.teamName}, chủ trì {detail.host.displayName}{detail.scheduledStartAt && <>, hẹn {formatTime(detail.scheduledStartAt, detail.timezone)} {formatDay(detail.scheduledStartAt, detail.timezone)}</>}</>}
        actions={detail.externalMeetingUrl && <Button asChild variant="outline"><a href={detail.externalMeetingUrl} target="_blank" rel="noreferrer">
          <ExternalLink aria-hidden />Mở link họp</a></Button>} />
      {terms.isPending && <Skeleton className="h-72" aria-label="Đang tải điều khoản" />}
      {terms.isError && <LoadError error={terms.error} onRetry={() => void terms.refetch()} />}
      {terms.isSuccess && (agreed ? <Entrance meeting={detail} /> : <Terms key={terms.data.termsVersion} terms={terms.data} meetingId={meetingId} inApp={detail.callMode === 'IN_APP'} />)}
    </section>
  )
}

function Terms({ terms, meetingId, inApp }: { terms: MeetingTerms; meetingId: string; inApp: boolean }) {
  const client = useQueryClient()
  const { busy, run } = useAction()
  const [declined, setDeclined] = useState(false)
  const reload = () => {
    void client.invalidateQueries({ queryKey: meetingKeys.terms(meetingId) })
    void client.invalidateQueries({ queryKey: meetingKeys.detail(meetingId) })
    void client.invalidateQueries({ queryKey: ['meetings', 'list'] })
  }
  const agree = () => run(async () => {
    try {
      const myConsent = await meetingsApi.consent(meetingId, terms.termsVersion)
      client.setQueryData<MeetingTerms>(meetingKeys.terms(meetingId), { ...terms, myConsent })
    } finally {
      // TERMS_OUTDATED (E1), INVALID_STATE (E2): tải bản mới.
      reload()
    }
  })
  if (declined) return (
    <Panel title="Bạn đã chọn không đồng ý">
      <p>MeetMate không ghi âm và không giám sát bạn. {inApp
        ? 'Cuộc họp này gọi video trong MeetMate nên bạn không vào được cuộc gọi, nhưng vẫn xem được biên bản sau khi phát hành.'
        : 'Bạn vẫn họp bình thường trên ứng dụng họp ngoài, và vẫn xem được biên bản sau khi phát hành.'}</p>
      <div className="flex gap-2">
        <Button variant="outline" onClick={() => setDeclined(false)}>Đọc lại điều khoản</Button>
        <Button asChild variant="ghost"><Link to="/meetings">Về danh sách cuộc họp</Link></Button>
      </div>
    </Panel>
  )
  return (
    <section aria-labelledby="terms-heading" className="space-y-4">
      <div className="space-y-1">
        <h2 id="terms-heading" className="text-lg font-semibold">Đọc trước khi vào phòng</h2>
        <p className="text-sm text-muted-foreground">Cuộc họp này được ghi lại. Bạn chỉ vào phòng trên MeetMate khi đồng ý các điều dưới đây.</p>
      </div>
      <ol className="sheet [--sheet-margin:3.5rem]">
        {terms.sections.map((section, index) => (
          <li key={section.key} className="sheet-row">
            <span>{index + 1}</span>
            <div className="space-y-1">
              <h3 className="font-semibold">{section.title}</h3>
              <p className="max-w-[75ch] text-sm leading-relaxed whitespace-pre-line">{section.body}</p>
            </div>
          </li>
        ))}
      </ol>
      <div className="flex flex-wrap gap-2">
        <Button disabled={busy} onClick={() => void agree()}>Tôi đồng ý</Button>
        <Button variant="ghost" disabled={busy} onClick={() => setDeclined(true)}>Không đồng ý</Button>
      </div>
    </section>
  )
}

function Entrance({ meeting }: { meeting: MeetingDetail }) {
  const client = useQueryClient()
  const navigate = useNavigate()
  const { busy, run } = useAction()
  const opensAt = meeting.status === 'SCHEDULED' && meeting.opensAt ? Date.parse(meeting.opensAt) : 0
  const [now, setNow] = useState(() => Date.now())
  const closed = opensAt > now
  useEffect(() => {
    if (!closed) return
    const timer = window.setTimeout(() => setNow(Date.now()), Math.min(opensAt - Date.now() + 500, 2_000_000_000))
    return () => window.clearTimeout(timer)
  }, [closed, opensAt])
  const lost = useStore(lostRoom) === meeting.meetingId
  const joined = meeting.myStatus === 'JOINED' && !lost
  const inApp = meeting.callMode === 'IN_APP'
  const watched = meeting.focusPolicy.enabled && meeting.focusPolicy.cameraEnabled
  const sendsAudio = meeting.captureMode === 'PER_DEVICE' || meeting.myRole === 'HOST'
  const live = '/meetings/' + encodeURIComponent(meeting.meetingId) + '/live'

  const join = () => run(async () => {
    try {
      const result = await meetingsApi.join(meeting.meetingId)
      client.setQueryData(meetingKeys.detail(meeting.meetingId), result.meeting)
      openRoom({ meetingId: meeting.meetingId, title: meeting.title, live: result.meeting.status === 'LIVE', inApp }, result.heartbeatIntervalSeconds)
      void navigate(live)
    } catch (error) {
      // Điều khoản vừa đổi, chưa tới giờ hoặc cuộc họp vừa kết thúc: hiện đúng bước phải làm.
      if (error instanceof ApiError && error.status === 409) {
        void client.invalidateQueries({ queryKey: meetingKeys.terms(meeting.meetingId) })
        void client.invalidateQueries({ queryKey: meetingKeys.detail(meeting.meetingId) })
      }
      throw error
    }
  })

  return (
    <div className="space-y-5">
      <div className="grid items-start gap-5 md:grid-cols-2">
        <Panel title="Thử mic">
          {sendsAudio ? <MicCheck /> : <p className="text-sm">Máy của bạn không gửi âm thanh trong cuộc họp này. Bạn vào phòng để xem phiên âm.</p>}
          <p className="text-sm text-muted-foreground">{CAPTURE_HINTS[meeting.captureMode as LiveCaptureMode]}</p>
        </Panel>
        <Panel title={watched || inApp ? 'Thử camera' : 'Giám sát tập trung'}>
          {inApp && !watched && <CameraTest />}
          {!meeting.focusPolicy.enabled ? <p className="text-sm">Cuộc họp này không bật giám sát.</p>
            : watched ? <CameraPreview />
            : <p className="text-sm">MeetMate nhắc riêng bạn khi rời ứng dụng họp quá lâu. Tên cửa sổ và nội dung màn hình không rời máy bạn. Bạn tự tạm dừng được bất cứ lúc nào.</p>}
        </Panel>
      </div>
      <div className="flex flex-wrap items-center gap-4">
        {joined ? <Button size="lg" asChild><Link to={live}><DoorOpen aria-hidden />Quay lại phòng họp</Link></Button>
          : <Button size="lg" disabled={busy || closed} onClick={() => void join()}><DoorOpen aria-hidden />Vào phòng</Button>}
        <p className="text-sm text-muted-foreground">
          {closed ? `Phòng mở lúc ${formatTime(meeting.opensAt!, meeting.timezone)}, ${formatDay(meeting.opensAt!, meeting.timezone).toLowerCase()}. Bạn đã đồng ý điều khoản.`
            : meeting.status === 'SCHEDULED' ? (inApp ? 'Vào phòng là nói chuyện được ngay, mic bật và camera tắt. Chưa ghi âm cho tới khi chủ trì bắt đầu.'
              : 'Vào phòng rồi chờ chủ trì bắt đầu. Chưa ghi âm cho tới lúc đó.')
            : 'Cuộc họp đang diễn ra. Vào phòng là MeetMate bắt đầu ghi' + (inApp ? ', mic bật và camera tắt.' : '.')}
        </p>
      </div>
    </div>
  )
}
