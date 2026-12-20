import { useEffect, useState } from 'react'
import { Link, useParams } from 'react-router'
import { LiveFocusPanel } from '@/components/features/focus/live-focus-panel'
import { watchTranscript, type Line } from '@/lib/live/transcript'
import { useSession } from '@/hooks/use-api'
import { LiveMicrophone } from './live-microphone'

function timestamp(ms: number) {
  const sec = Math.floor(ms / 1000)
  return [Math.floor(sec / 3600), Math.floor(sec / 60) % 60, sec % 60].map(v => String(v).padStart(2, '0')).join(':')
}

export function LiveTranscript({ meetingId }: { meetingId: string }) {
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
  const sorted = [...lines.values()].sort((a, b) => a.startMs - b.startMs || a.segmentId.localeCompare(b.segmentId))
  return (
    <section aria-labelledby="live-transcript-heading" className="max-w-3xl space-y-4">
      <h1 id="live-transcript-heading" className="text-2xl font-semibold">Phiên âm trực tiếp</h1>
      {!denied && session.user && <LiveMicrophone meetingId={meetingId} userId={session.user.userId} />}
      {status && <p role="status">{status}</p>}
      {lagging && <p role="status">Phiên âm đang chậm</p>}
      {dropped && <p role="status">Mất một phần âm thanh</p>}
      {!status && sorted.length === 0 && !partial && <p>Chưa có đoạn phiên âm.</p>}
      <ol aria-label="Các đoạn phiên âm" className="divide-y">
        {sorted.map(line => <li key={line.segmentId} className="py-3">
          <strong>{line.speakerName}</strong> <span className="text-sm text-muted-foreground">{timestamp(line.startMs)}</span>
          <p>{line.text}</p>
        </li>)}
      </ol>
      {partial && <p aria-label="Phiên âm tạm của bạn" className="text-muted-foreground">{partial.text}</p>}
    </section>
  )
}

export function LiveTranscriptPage() {
  const { meetingId = '' } = useParams()
  const session = useSession()
  return <div className="space-y-4">
    <Link className="text-sm underline" to={'/meetings/' + encodeURIComponent(meetingId)}>
      Chi tiết cuộc họp và bản phiên âm
    </Link>
    <div className="grid items-start gap-6 md:grid-cols-[minmax(0,1fr)_17rem] xl:gap-8 xl:grid-cols-[minmax(0,1fr)_20rem]">
      <div className="md:order-last"><LiveFocusPanel key={meetingId} meetingId={meetingId} /></div>
      <LiveTranscript key={meetingId + '/' + session.user?.userId} meetingId={meetingId} />
    </div>
  </div>
}
