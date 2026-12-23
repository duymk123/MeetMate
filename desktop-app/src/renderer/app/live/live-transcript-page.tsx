import { useQueryClient } from '@tanstack/react-query'
import { useEffect, useRef, useState } from 'react'
import { Link, useParams } from 'react-router'
import { CallStage } from '@/components/features/call/call-stage'
import { LiveFocusPanel } from '@/components/features/focus/live-focus-panel'
import { MyCamera } from '@/components/features/focus/my-camera'
import { BookmarksPanel } from '@/components/features/meeting/bookmarks-panel'
import { MeetingStatusBadge } from '@/components/features/meeting/meeting-status-badge'
import { PeopleList } from '@/components/features/meeting/people-list'
import { MeetingClock, RoomControls } from '@/components/features/meeting/room-controls'
import { PageHeader, Panel } from '@/components/features/shell/page-header'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/skeleton'
import { useMeeting } from '@/hooks/use-meeting'
import { meetingKeys, type MeetingDetail } from '@/lib/api/meetings'
import { formatOffset as timestamp } from '@/lib/format'
import { closeRoom, lostRoom, openRoom, resumeRecording } from '@/lib/meeting/room'
import { watchTranscript, type Line } from '@/lib/live/transcript'
import { useStore } from '@/lib/store'
import { useSession } from '@/hooks/use-api'
import { LiveMicrophone } from './live-microphone'

/**
 * `sendsAudio` sai: máy này không gửi âm thanh theo chế độ thu âm (UC-MEET-05 A2). `inApp`: họp trong MeetMate, nút mic
 * nằm ở cuộc gọi và phiên âm cuộn trong khung riêng để hình không trôi khỏi màn hình.
 */
export function LiveTranscript({ meetingId, autoStart = false, sendsAudio = true, inApp = false }: {
  meetingId: string; autoStart?: boolean; sendsAudio?: boolean; inApp?: boolean
}) {
  const session = useSession()
  const [lines, setLines] = useState<Map<string, Line>>(new Map())
  const [partial, setPartial] = useState<{ text: string; startMs: number } | null>(null)
  const [lagging, setLagging] = useState(false)
  const [dropped, setDropped] = useState(false)
  const [denied, setDenied] = useState(false)
  const [status, setStatus] = useState('Đang tải phiên âm…')
  useEffect(() => {
    if (!partial) return
    // Tiếng lọt mic bị đánh dấu trùng sẽ không có bản tin chốt riêng cho máy này.
    const timer = setTimeout(() => setPartial(null), 8000)
    return () => clearTimeout(timer)
  }, [partial])
  useEffect(() => watchTranscript(meetingId, {
    history(items) {
      setLines(new Map(items.map(item => [item.segmentId, item])))
      setStatus('')
    },
    final(item) {
      setLines(current => new Map(current).set(item.segmentId, item))
      if (item.speakerKey === 'user:' + session.user?.userId || item.speakerKey.startsWith('label:')) {
        setPartial(p => p && p.startMs <= item.endMs ? null : p)
      }
      setStatus('')
    },
    audio(frame) {
      if (frame.type === 'partial') setPartial(frame)
      else if (frame.type === 'lagging') setLagging(frame.lagging)
      else if (frame.type === 'dropped') setDropped(true)
      else if (frame.type === 'released') { setPartial(null); setLagging(false) }
    },
    error(message, clear) {
      setStatus(message)
      if (clear) { setDenied(true); setLines(new Map()); setPartial(null); setLagging(false); setDropped(false) }
    },
  }), [meetingId, session.user?.userId])
  const end = useRef<HTMLDivElement>(null)
  const frame = useRef<HTMLDivElement>(null)
  const count = lines.size
  // Đang xem cuối trang thì cuộn theo câu mới; đã cuộn lên đọc lại thì để yên.
  useEffect(() => {
    const box = inApp ? frame.current : end.current?.closest('main')
    if (!box || box.scrollHeight - box.scrollTop - box.clientHeight >= 240) return
    if (inApp) box.scrollTop = box.scrollHeight
    else end.current?.scrollIntoView?.({ block: 'end' })
  }, [count, inApp, partial])
  const sorted = [...lines.values()].sort((a, b) => a.startMs - b.startMs || a.segmentId.localeCompare(b.segmentId))
  return (
    <section aria-labelledby="live-transcript-heading" className="space-y-4">
      {!inApp && !denied && session.user && (sendsAudio
        ? <LiveMicrophone meetingId={meetingId} userId={session.user.userId} autoStart={autoStart} />
        : <p className="rounded-lg border bg-card p-4 text-sm">Máy của bạn không gửi âm thanh trong cuộc họp này, chỉ xem phiên âm.</p>)}
      <h2 id="live-transcript-heading" className="text-lg font-semibold">Phiên âm trực tiếp</h2>
      {status && <p role="status" className="text-sm text-muted-foreground">{status}</p>}
      {lagging && <p role="status" className="text-sm text-warning">Phiên âm đang chậm</p>}
      {dropped && <p role="status" className="text-sm text-warning">Mất một phần âm thanh</p>}
      {!status && sorted.length === 0 && !partial && <p className="text-sm text-muted-foreground">Chưa có đoạn phiên âm.</p>}
      {(sorted.length > 0 || partial) && <div ref={frame} role={inApp ? 'region' : undefined} aria-label={inApp ? 'Khung phiên âm' : undefined}
        tabIndex={inApp ? 0 : undefined} className={inApp ? 'max-h-96 overflow-y-auto rounded-lg' : undefined}><div className="sheet">
        <ol aria-label="Các đoạn phiên âm">
          {sorted.map(line => <li key={line.segmentId} className="sheet-row">
            <span>{timestamp(line.startMs)}</span>
            <div>
              <strong className="text-sm font-semibold text-primary">{line.speakerName}</strong>
              <p className="leading-relaxed">{line.text}</p>
            </div>
          </li>)}
        </ol>
        {partial && <div className="sheet-row border-t">
          <span aria-hidden>{timestamp(partial.startMs)}</span>
          <p aria-label="Phiên âm tạm của bạn" className="text-muted-foreground">{partial.text}</p>
        </div>}
      </div></div>}
      <div ref={end} />
    </section>
  )
}

/** SCR-11 Phòng họp trực tiếp: cuộc gọi (họp trong MeetMate), phiên âm, mic, điều khiển của chủ trì, người trong phòng, đánh dấu, giám sát. */
export function LiveTranscriptPage() {
  const { meetingId = '' } = useParams()
  const session = useSession()
  // Khung giám sát (LiveFocusPanel) dùng chung khóa cache và tự hiện lỗi, nên ở đây lỗi chỉ ẩn phần điều khiển.
  const meeting = useMeeting(meetingId).data
  const userId = session.user?.userId ?? ''
  const client = useQueryClient()
  // Server báo không còn trong phòng: dữ liệu đang hiện đã cũ, tải lại và mời vào lại.
  const lost = useStore(lostRoom) === meetingId
  useEffect(() => {
    if (lost) void client.invalidateQueries({ queryKey: meetingKeys.detail(meetingId) })
  }, [client, lost, meetingId])
  const joined = meeting?.myStatus === 'JOINED' && !lost
  const over = meeting?.status === 'ENDED' || meeting?.status === 'CANCELLED'
  const title = meeting?.title ?? ''
  const status = meeting?.status
  const inApp = meeting?.callMode === 'IN_APP'
  useEffect(() => {
    if (!status) return
    if (joined && !over) openRoom({ meetingId, title, live: status === 'LIVE', inApp })
    else closeRoom(meetingId)
  }, [inApp, joined, meetingId, over, status, title])
  const me = meeting?.invitees?.find(person => person.userId === userId)
  const sendsAudio = me?.sendsAudio !== false
  const autoStart = joined && status === 'LIVE' && me?.sendsAudio === true && meeting?.consentRequired === false
  const allowed = inApp && joined && !over && meeting?.consentRequired === false
  useEffect(() => {
    if (allowed) resumeRecording()
  }, [allowed, meetingId])

  if (over) return <MeetingOver meetingId={meetingId} title={title} cancelled={status === 'CANCELLED'} />
  return <div className="space-y-5">
    <PageHeader title={title || 'Phòng họp'}
      badges={meeting && <><MeetingStatusBadge status={meeting.status} /><MeetingClock meeting={meeting} /></>}
      description={meeting?.teamName}
      actions={meeting && joined && <RoomControls meeting={meeting} />} />
    {!meeting && <Skeleton className="h-9 w-80" aria-label="Đang tải phòng họp" />}
    {meeting && <RoomNotice meeting={meeting} joined={joined} />}
    <div className="grid items-start gap-6 md:grid-cols-[minmax(0,1fr)_17rem] xl:grid-cols-[minmax(0,1fr)_20rem]">
      <div className="space-y-6">
        {meeting && inApp && joined && <CallStage meeting={meeting} />}
        <LiveTranscript key={meetingId + '/' + userId} meetingId={meetingId} autoStart={autoStart} sendsAudio={sendsAudio} inApp={inApp} />
      </div>
      {/* self-stretch: ô camera dính ở đầu khi cuộn đọc phiên âm dài. */}
      <div className="space-y-5 self-stretch">
        <MyCamera meetingId={meetingId} inApp={inApp} />
        <div className="rounded-lg border bg-card p-5"><LiveFocusPanel key={meetingId} meetingId={meetingId} /></div>
        {meeting?.invitees && <Panel title={'Trong phòng (' + meeting.invitees.filter(person => person.status === 'JOINED').length + ')'}>
          <PeopleList people={meeting.invitees} live camera={inApp || (meeting.focusPolicy.enabled && meeting.focusPolicy.cameraEnabled)} />
        </Panel>}
        {meeting && joined && status !== 'SCHEDULED' && <BookmarksPanel meetingId={meetingId} userId={userId} active={status === 'LIVE'} />}
      </div>
    </div>
  </div>
}

function RoomNotice({ meeting, joined }: { meeting: MeetingDetail; joined: boolean }) {
  const box = 'flex flex-wrap items-center gap-3 rounded-lg p-4 text-sm'
  if (!joined || meeting.consentRequired) return <div role="status" className={box + ' bg-warning/12'}>
    <p className="mr-auto">{joined ? 'Điều khoản vừa thay đổi, bạn cần đồng ý lại để tiếp tục gửi âm thanh.' : 'Bạn không ở trong phòng này nên giọng của bạn không được ghi.'}</p>
    <Button asChild size="sm"><Link to={'/meetings/' + encodeURIComponent(meeting.meetingId) + '/lobby'}>{joined ? 'Đọc điều khoản' : 'Vào phòng'}</Link></Button>
  </div>
  const inApp = meeting.callMode === 'IN_APP'
  if (meeting.status === 'SCHEDULED') return <p role="status" className={box + ' bg-primary/10'}>
    {meeting.myRole === 'HOST' ? 'Chưa ghi âm. Bấm "Bắt đầu" khi mọi người đã sẵn sàng.' : 'Đang chờ chủ trì bắt đầu. MeetMate chưa ghi âm.'}
    {inApp && ' Người trong phòng đã nghe và thấy nhau được.'}
  </p>
  if (meeting.status === 'PAUSED') return <p role="status" className={box + ' bg-warning/12'}>
    Đang tạm dừng ghi âm. Lời nói lúc này không được ghi lại{inApp && ', nhưng mọi người vẫn nghe và thấy nhau'}.
  </p>
  return null
}

function MeetingOver({ meetingId, title, cancelled }: { meetingId: string; title: string; cancelled: boolean }) {
  const path = '/meetings/' + encodeURIComponent(meetingId)
  return <section className="mx-auto max-w-2xl space-y-5 pt-10">
    <PageHeader title={cancelled ? 'Cuộc họp đã bị hủy' : 'Cuộc họp đã kết thúc'} description={title} />
    {cancelled ? <Button asChild variant="outline"><Link to="/meetings">Về danh sách cuộc họp</Link></Button> : <>
      <p>Ghi âm và giám sát đã dừng. AI đang tạo biên bản. Chủ trì sẽ nhận thông báo khi bản nháp sẵn sàng, bạn có thể làm việc khác trong lúc chờ.</p>
      <div className="flex flex-wrap gap-2">
        <Button asChild><Link to={path + '/minutes'}>Xem tiến độ biên bản</Link></Button>
        <Button asChild variant="outline"><Link to={path}>Xem phiên âm</Link></Button>
      </div>
    </>}
  </section>
}
