import { Client } from '@stomp/stompjs'
import { transcriptPage } from '@/lib/api/transcripts'

export type Line = {
  segmentId: string
  startMs: number
  endMs: number
  speakerKey: string
  speakerName: string
  text: string
  confidence: number
}

type RestLine = Omit<Line, 'speakerKey' | 'speakerName'> & {
  speaker: { speakerKey: string; displayName: string }
}
type AudioMessage = { type: 'partial'; text: string; startMs: number } | { type: 'status'; transcriptionLagging: boolean }
const localAudio = new EventTarget()

// NEN-DESK-04 gọi khi mở /ws/audio. Khung phiên âm chỉ nghe partial và status của máy này.
export function bindTranscriptAudio(meetingId: string, socket: WebSocket) {
  function receive(event: MessageEvent) {
    if (typeof event.data !== 'string') return
    let frame
    try { frame = JSON.parse(event.data) } catch { return }
    if (frame?.type === 'partial' && typeof frame.text === 'string' && Number.isFinite(frame.startMs)
      || frame?.type === 'status' && typeof frame.transcriptionLagging === 'boolean') {
      localAudio.dispatchEvent(new CustomEvent(meetingId, { detail: frame }))
    }
  }
  socket.addEventListener('message', receive)
  return () => socket.removeEventListener('message', receive)
}

type Token = { accessToken: string; expiresIn: number }
async function token(): Promise<Token> {
  const bridge = window.meetmate as { auth?: { accessToken(): Promise<Token | null> } } | undefined
  const result = await bridge?.auth?.accessToken()
  if (!result?.accessToken) throw new Error('Vui lòng đăng nhập lại.')
  return result
}

type Listeners = {
  history(lines: Line[]): void
  final(line: Line): void
  audio(frame: AudioMessage): void
  error(message: string, clear?: boolean): void
}

export function watchTranscript(meetingId: string, listeners: Listeners) {
  const abort = new AbortController()
  let active = true
  let refresh: ReturnType<typeof setTimeout> | undefined
  let reading = false
  let readAgain = false
  let arrivals: Line[] = []
  let retryDelay = 1000
  const client = new Client({
    brokerURL: new URL('/ws/realtime', import.meta.env.VITE_WS_BASE_URL).toString(),
    reconnectDelay: retryDelay, heartbeatIncoming: 10000, heartbeatOutgoing: 10000,
  })
  const stop = () => {
    active = false
    abort.abort()
    clearTimeout(refresh)
    void client.deactivate()
    localAudio.removeEventListener(meetingId, onAudio)
  }
  function onAudio(event: Event) { listeners.audio((event as CustomEvent<AudioMessage>).detail) }

  async function history() {
    if (reading) { readAgain = true; return }
    reading = true
    arrivals = []
    try {
      let { accessToken } = await token()
      let from = 0
      const lines: Line[] = []
      while (active) {
        let response = await transcriptPage(meetingId, from, accessToken, abort.signal)
        if (response.status === 401 && active) {
          accessToken = (await token()).accessToken
          response = await transcriptPage(meetingId, from, accessToken, abort.signal)
        }
        if ([401, 403, 404, 410].includes(response.status)) {
          if (active) listeners.error(response.status === 410 ? 'Phiên âm đã hết hạn lưu.' : 'Bạn không có quyền xem phiên âm.', true)
          stop()
          return
        }
        if (!response.ok) throw new Error('Chưa tải được phiên âm.')
        const page = await response.json() as { segments: RestLine[]; hasMore: boolean; nextFromMs?: number }
        lines.push(...page.segments.map(s => ({ ...s, speakerKey: s.speaker.speakerKey, speakerName: s.speaker.displayName })))
        if (!page.hasMore) break
        if (page.nextFromMs === undefined || page.nextFromMs <= from) throw new Error('Mốc phiên âm không hợp lệ.')
        from = page.nextFromMs
      }
      if (active) listeners.history([...lines, ...arrivals])
    } catch (error) {
      if (active) listeners.error(error instanceof Error ? error.message : 'Chưa tải được phiên âm.')
    } finally {
      reading = false
      arrivals = []
      if (active && readAgain) { readAgain = false; void history() }
    }
  }

  client.beforeConnect = async () => {
    try {
      const auth = await token()
      client.connectHeaders = { Authorization: 'Bearer ' + auth.accessToken }
      clearTimeout(refresh)
      if (active && Number.isFinite(auth.expiresIn)) {
        refresh = setTimeout(() => client.forceDisconnect(), Math.max(1000, (auth.expiresIn - 15) * 1000))
      }
    } catch {
      if (active) listeners.error('Vui lòng đăng nhập lại.', true)
      stop()
    }
  }
  client.onConnect = () => {
    retryDelay = client.reconnectDelay = 1000
    const receipt = 'transcript-' + crypto.randomUUID()
    client.watchForReceipt(receipt, () => { if (active) void history() })
    client.subscribe('/topic/meetings/' + meetingId + '/transcript', message => {
      const item = JSON.parse(message.body)
      if (active && item.meetingId === meetingId) {
        if (reading) arrivals.push(item)
        listeners.final(item)
      }
    }, { receipt })
    void history()
  }
  client.onStompError = frame => {
    if (active && /FORBIDDEN|UNAUTHORIZED/.test(frame.headers.message ?? '')) {
      listeners.error('Bạn không có quyền xem phiên âm.', true)
      stop()
    }
  }
  client.onWebSocketClose = () => {
    if (active) {
      listeners.error('Đang kết nối lại phiên âm trực tiếp…')
      client.reconnectDelay = retryDelay
      retryDelay = Math.min(30000, retryDelay * 2)
    }
  }
  localAudio.addEventListener(meetingId, onAudio)
  void history()
  client.activate()
  return stop
}
