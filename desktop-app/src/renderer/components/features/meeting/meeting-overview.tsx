import { useQueryClient } from '@tanstack/react-query'
import { DoorOpen, ExternalLink, Pencil } from 'lucide-react'
import { useState } from 'react'
import { Link, Navigate } from 'react-router'
import { toast } from 'sonner'
import { MeetingStatusBadge } from '@/components/features/meeting/meeting-status-badge'
import { PeopleList } from '@/components/features/meeting/people-list'
import { ConfirmDialog } from '@/components/features/shell/confirm-dialog'
import { Field } from '@/components/features/shell/field'
import { PageHeader, Panel } from '@/components/features/shell/page-header'
import { LoadError } from '@/components/features/shell/states'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/skeleton'
import { Textarea } from '@/components/ui/textarea'
import { useAction } from '@/hooks/use-api'
import { useMeeting } from '@/hooks/use-meeting'
import { meetingKeys, meetingsApi, type MeetingDetail } from '@/lib/api/meetings'
import { formatDay, formatDuration, formatTime } from '@/lib/format'
import { CALL_LABELS, CAPTURE_LABELS, FOCUS_LEVEL_LABELS } from '@/lib/meeting/labels'

/** Chi tiết cuộc họp chưa diễn ra hoặc đã hủy (SCR-08, UC-MEET-02, UC-MEET-03 bước 3). Đang họp thì mở phòng chờ. */
export function MeetingOverview({ meetingId }: { meetingId: string }) {
  const meeting = useMeeting(meetingId)
  if (meeting.isPending) return <Skeleton className="h-72" aria-label="Đang tải cuộc họp" />
  if (meeting.isError) return <LoadError error={meeting.error} onRetry={() => void meeting.refetch()} />
  if (meeting.data.status === 'LIVE' || meeting.data.status === 'PAUSED') return <Navigate to="lobby" replace />
  return <Overview meeting={meeting.data} />
}

function Overview({ meeting }: { meeting: MeetingDetail }) {
  const [cancelling, setCancelling] = useState(false)
  const scheduled = meeting.status === 'SCHEDULED'
  const host = meeting.myRole === 'HOST'
  const at = meeting.scheduledStartAt
  return (
    <section className="space-y-6">
      <PageHeader title={meeting.title} back={{ to: '/meetings', label: 'Cuộc họp' }}
        badges={<><MeetingStatusBadge status={meeting.status} />{scheduled && meeting.consentRequired && <Badge variant="warning">Cần đồng ý điều khoản</Badge>}</>}
        description={<Link className="hover:text-primary hover:underline" to={'/teams/' + encodeURIComponent(meeting.teamId)}>{meeting.teamName}</Link>}
        actions={scheduled && <>
          {host && <Button variant="outline" onClick={() => setCancelling(true)}>Hủy cuộc họp</Button>}
          {host && <Button asChild variant="outline"><Link to="edit"><Pencil aria-hidden />Sửa</Link></Button>}
          <Button asChild><Link to="lobby"><DoorOpen aria-hidden />Vào phòng chờ</Link></Button>
        </>} />
      <div className="grid items-start gap-5 lg:grid-cols-[minmax(0,1fr)_20rem]">
        <div className="space-y-5">
          <Panel>
            <dl className="grid grid-cols-[9rem_minmax(0,1fr)] gap-x-4 gap-y-3 text-sm">
              <dt className="text-muted-foreground">Thời gian</dt>
              <dd className="font-medium">{at ? formatTime(at, meeting.timezone) + ', ' + formatDay(at, meeting.timezone) : 'Chưa có giờ'}
                {meeting.expectedDurationMinutes && <span className="block font-normal text-muted-foreground">Dự kiến {formatDuration(meeting.expectedDurationMinutes * 60)}, giờ {meeting.timezone}</span>}
              </dd>
              <dt className="text-muted-foreground">Họp ở</dt>
              <dd>{CALL_LABELS[meeting.callMode ?? 'EXTERNAL']}</dd>
              {meeting.externalMeetingUrl && <>
                <dt className="text-muted-foreground">Link họp</dt>
                <dd><a className="inline-flex max-w-full items-center gap-1.5 font-medium text-primary underline" href={meeting.externalMeetingUrl} target="_blank" rel="noreferrer">
                  <span className="truncate">{meeting.externalMeetingUrl}</span><ExternalLink className="size-3.5 shrink-0" aria-hidden /></a></dd>
              </>}
              <dt className="text-muted-foreground">Cách thu âm</dt>
              <dd>{CAPTURE_LABELS[meeting.captureMode]}</dd>
              <dt className="text-muted-foreground">Giám sát tập trung</dt>
              <dd>{meeting.focusPolicy.enabled
                ? `Bật, mức ${FOCUS_LEVEL_LABELS[meeting.focusPolicy.level].toLowerCase()}, ${meeting.focusPolicy.cameraEnabled ? 'có dùng camera' : 'không dùng camera'}`
                : 'Tắt'}</dd>
              <dt className="text-muted-foreground">Tóm tắt bằng</dt>
              <dd>{meeting.llmMode === 'EXTERNAL_API' ? 'Dịch vụ AI bên ngoài' : 'AI chạy nội bộ'}</dd>
              {meeting.description && <><dt className="text-muted-foreground">Mô tả</dt><dd className="break-words whitespace-pre-wrap">{meeting.description}</dd></>}
            </dl>
          </Panel>
          <section className="space-y-2">
            <h2 className="font-semibold">Chương trình họp</h2>
            {meeting.agenda?.length ? <ol className="sheet [--sheet-margin:3.5rem]">
              {meeting.agenda.map((item, index) => <li key={item.position} className="sheet-row"><span>{index + 1}</span><span>{item.title}</span></li>)}
            </ol> : <p className="text-sm text-muted-foreground">Chủ trì chưa viết chương trình họp.</p>}
          </section>
        </div>
        <Panel title={`Người được mời (${(meeting.invitees ?? []).filter((person) => person.status !== 'REMOVED').length})`}>
          <PeopleList people={meeting.invitees ?? []} />
        </Panel>
      </div>
      <CancelMeeting meeting={meeting} open={cancelling} onClose={() => setCancelling(false)} />
    </section>
  )
}

function CancelMeeting({ meeting, open, onClose }: { meeting: MeetingDetail; open: boolean; onClose(): void }) {
  const client = useQueryClient()
  const { busy, run } = useAction()
  const [reason, setReason] = useState('')
  const cancel = () => run(() => meetingsApi.cancel(meeting.meetingId, reason.trim() || undefined), (saved) => {
    client.setQueryData(meetingKeys.detail(meeting.meetingId), saved)
    void client.invalidateQueries({ queryKey: meetingKeys.all })
    toast.success('Đã hủy cuộc họp và báo cho người được mời.')
    onClose()
  })
  return (
    <ConfirmDialog open={open} title="Hủy cuộc họp này?" description="Mọi người được mời sẽ nhận thông báo. Không mở lại được cuộc họp đã hủy."
      confirmLabel="Hủy cuộc họp" cancelLabel="Giữ lại" destructive busy={busy} onConfirm={() => void cancel()} onClose={onClose}>
      <Field id="cancel-reason" label="Lý do (tùy chọn)">
        <Textarea id="cancel-reason" maxLength={500} value={reason} onChange={(event) => setReason(event.target.value)} />
      </Field>
    </ConfirmDialog>
  )
}
