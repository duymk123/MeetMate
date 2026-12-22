import { useQueryClient } from '@tanstack/react-query'
import { CirclePause, CirclePlay, LogOut, Play, Square } from 'lucide-react'
import { useEffect, useState } from 'react'
import { useNavigate } from 'react-router'
import { toast } from 'sonner'
import { ConfirmDialog } from '@/components/features/shell/confirm-dialog'
import { Button } from '@/components/ui/button'
import { useAction } from '@/hooks/use-api'
import { ApiError } from '@/lib/api/errors'
import { meetingKeys, meetingsApi, type MeetingDetail } from '@/lib/api/meetings'
import { formatOffset, formatTime } from '@/lib/format'
import { closeRoom, leaveRoom } from '@/lib/meeting/room'

const AUTO_END_WARNING_MS = 10 * 60_000

/** Đồng hồ cuộc họp tính từ lúc bắt đầu, và lời nhắc chủ trì trước khi tự kết thúc (UC-MEET-09 A1). */
export function MeetingClock({ meeting }: { meeting: MeetingDetail }) {
  const [now, setNow] = useState(() => Date.now())
  useEffect(() => {
    const timer = window.setInterval(() => setNow(Date.now()), 1000)
    return () => window.clearInterval(timer)
  }, [])
  if (!meeting.startedAt) return null
  const endsAt = meeting.autoEndAt ? Date.parse(meeting.autoEndAt) : null
  return <>
    <span className="text-lg font-semibold tabular-nums" aria-label="Thời gian đã họp">{formatOffset(Math.max(0, now - Date.parse(meeting.startedAt)))}</span>
    {meeting.myRole === 'HOST' && endsAt !== null && endsAt > now && endsAt - now <= AUTO_END_WARNING_MS &&
      <span role="status" className="rounded-md bg-warning/12 px-3 py-1 text-sm text-warning">Cuộc họp tự kết thúc lúc {formatTime(meeting.autoEndAt!)}</span>}
  </>
}

/** Nút điều khiển của SCR-11: bắt đầu, tạm dừng, tiếp tục, kết thúc (UC-MEET-06, 07, 09) và rời phòng (UC-MEET-05 A3). */
export function RoomControls({ meeting }: { meeting: MeetingDetail }) {
  const client = useQueryClient()
  const navigate = useNavigate()
  const { busy, run } = useAction()
  const [ending, setEnding] = useState(false)
  const host = meeting.myRole === 'HOST'
  const id = meeting.meetingId

  const change = (action: 'start' | 'pause' | 'resume' | 'end', done: string) => run(async () => {
    try {
      const saved = await meetingsApi.change(id, action)
      client.setQueryData(meetingKeys.detail(id), saved)
      void client.invalidateQueries({ queryKey: ['meetings', 'list'] })
      if (action === 'end') closeRoom(id)
      setEnding(false)
      toast.success(done)
    } catch (error) {
      if (!(error instanceof ApiError) || error.status !== 409) throw error
      const current = await client.fetchQuery({ queryKey: meetingKeys.detail(id), queryFn: () => meetingsApi.detail(id), staleTime: 0 })
      // Bấm lặp hoặc phản hồi trước bị mất: đã ở đúng trạng thái thì coi như xong (UC-MEET-06 E2).
      const wanted = { start: 'LIVE', resume: 'LIVE', pause: 'PAUSED', end: 'ENDED' }[action]
      if (current.status !== wanted) throw error
      setEnding(false)
    }
  })
  const leave = () => run(async () => {
    await leaveRoom(id)
    void client.invalidateQueries({ queryKey: meetingKeys.detail(id) })
    void navigate('/meetings/' + encodeURIComponent(id) + '/lobby')
  })

  return (
    <div className="flex flex-wrap items-center gap-2">
      {host && meeting.status === 'SCHEDULED' && <Button disabled={busy} onClick={() => void change('start', 'Cuộc họp đã bắt đầu.')}><Play aria-hidden />Bắt đầu</Button>}
      {host && meeting.status === 'LIVE' && <Button variant="outline" disabled={busy} onClick={() => void change('pause', 'Đã tạm dừng ghi âm.')}><CirclePause aria-hidden />Tạm dừng ghi</Button>}
      {host && meeting.status === 'PAUSED' && <Button disabled={busy} onClick={() => void change('resume', 'Đang ghi âm lại.')}><CirclePlay aria-hidden />Tiếp tục ghi</Button>}
      <Button variant="outline" disabled={busy} onClick={() => void leave()}><LogOut aria-hidden />Rời phòng</Button>
      {host && meeting.status !== 'SCHEDULED' && <Button variant="destructive" disabled={busy} onClick={() => setEnding(true)}><Square aria-hidden />Kết thúc cuộc họp</Button>}
      <ConfirmDialog open={ending} title="Kết thúc cuộc họp?" cancelLabel="Họp tiếp" confirmLabel="Kết thúc" destructive busy={busy}
        description="Ghi âm dừng với mọi người và AI bắt đầu tạo biên bản. Không mở lại được cuộc họp đã kết thúc."
        onConfirm={() => void change('end', 'Cuộc họp đã kết thúc.')} onClose={() => setEnding(false)} />
    </div>
  )
}
