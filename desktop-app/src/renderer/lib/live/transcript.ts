import { subscribeAudioSession, type SessionUpdate } from '@/audio/session'
import { ApiError } from '@/lib/api/errors'
import { transcriptPage, type RestLine } from '@/lib/api/transcripts'
import { realtime } from '@/lib/realtime/connection'

export type Line = Omit<RestLine, 'speaker'> & { speakerKey: string; speakerName: string }

type Listeners = {
  history(lines: Line[]): void
  final(line: Line): void
  audio(frame: SessionUpdate): void
  error(message: string, clear?: boolean): void
}

function isLine(value: unknown, meetingId: string): value is Line {
  if (!value || typeof value !== 'object') return false
  const item = value as Record<string, unknown>
  return item.meetingId === meetingId && typeof item.segmentId === 'string'
    && typeof item.speakerKey === 'string' && typeof item.speakerName === 'string'
    && typeof item.text === 'string' && Number.isFinite(item.startMs)
    && Number.isFinite(item.endMs) && Number.isFinite(item.confidence)
}

export function watchTranscript(meetingId: string, listeners: Listeners) {
  const abort = new AbortController()
  let reading = false
  let readAgain = false
  let arrivals: Line[] = []

  function stop() {
    abort.abort()
    unsubscribe()
    offAudio()
    offStatus()
  }

  function denied(status: number) {
    listeners.error(status === 410 ? 'Phiên âm đã hết hạn lưu.' : 'Bạn không có quyền xem phiên âm.', true)
    stop()
  }

  async function history() {
    if (reading) { readAgain = true; return }
    reading = true
    arrivals = []
    try {
      let from = 0
      const lines: Line[] = []
      while (!abort.signal.aborted) {
        const page = await transcriptPage(meetingId, from, abort.signal)
        lines.push(...page.segments.map(({ speaker, ...line }) => ({
          ...line, speakerKey: speaker.speakerKey, speakerName: speaker.displayName,
        })))
        if (!page.hasMore) break
        if (page.nextFromMs == null || page.nextFromMs <= from) throw new Error('Mốc phiên âm không hợp lệ.')
        from = page.nextFromMs
      }
      if (!abort.signal.aborted) listeners.history([...lines, ...arrivals])
    } catch (error) {
      if (abort.signal.aborted) return
      if (error instanceof ApiError && [401, 403, 404, 410].includes(error.status)) denied(error.status)
      else listeners.error('Chưa tải được phiên âm.')
    } finally {
      reading = false
      arrivals = []
      if (!abort.signal.aborted && readAgain) { readAgain = false; void history() }
    }
  }

  const offAudio = subscribeAudioSession(meetingId, event => {
    if (event.type === 'stopped' && event.reason === 'FORBIDDEN') denied(403)
    else listeners.audio(event)
  })
  const offStatus = realtime.status.subscribe(() => {
    if (realtime.status.get() === 'reconnecting') listeners.error('Đang kết nối lại phiên âm trực tiếp…')
  })
  const unsubscribe = realtime.subscribe('/topic/meetings/' + meetingId + '/transcript', item => {
    if (abort.signal.aborted || !isLine(item, meetingId)) return
    if (reading) arrivals.push(item)
    listeners.final(item)
  }, { onResync: () => void history(), onError: () => denied(403) })
  void history()
  return stop
}
