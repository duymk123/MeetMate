import type { ScreenChoice } from '@shared/ipc'
import { Mic, MicOff, MonitorUp, MonitorX, RotateCcw, Video, VideoOff } from 'lucide-react'
import { useState } from 'react'
import { SendingLevel } from '@/components/features/meeting/sending-level'
import { Button } from '@/components/ui/button'
import type { MeetingStatus } from '@/lib/api/meetings'
import { call } from '@/lib/call/call'
import { captureBridge } from '@/lib/desktop'
import { recording, resumeRecording } from '@/lib/meeting/room'
import { useStore } from '@/lib/store'

/** Nút của cuộc gọi: mic (chung với phiên âm), camera, chia sẻ màn hình (UC-MEET-05 A5, A7). */
export function CallControls({ status }: { status: MeetingStatus }) {
  const state = useStore(call.state)
  const [screens, setScreens] = useState<ScreenChoice[]>([])
  const [unsupported, setUnsupported] = useState(false)
  const connected = state.status === 'connected'

  async function share(): Promise<void> {
    if (state.sharing) return call.stopShare()
    const found = await (captureBridge()?.screens() ?? Promise.resolve([])).catch(() => [])
    setUnsupported(found.length === 0)
    // Một màn hình thì chia sẻ luôn.
    if (found.length > 1) setScreens(found)
    else if (found[0]) await call.shareScreen(found[0].screenId)
  }
  function choose(screen: ScreenChoice): void {
    setScreens([])
    void call.shareScreen(screen.screenId)
  }

  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-center gap-2">
        <Button variant={state.micOn ? 'outline' : 'default'} onClick={() => call.setMicOn(!state.micOn)}>
          {state.micOn ? <MicOff aria-hidden /> : <Mic aria-hidden />}{state.micOn ? 'Tắt mic' : 'Bật mic'}
        </Button>
        <Button variant="outline" disabled={!connected || state.busy} onClick={() => void call.setCamera(!state.cameraOn)}>
          {state.cameraOn ? <VideoOff aria-hidden /> : <Video aria-hidden />}{state.cameraOn ? 'Tắt camera' : 'Bật camera'}
        </Button>
        <Button variant={state.sharing ? 'destructive' : 'outline'} disabled={!connected || state.busy} onClick={() => void share()}>
          {state.sharing ? <MonitorX aria-hidden /> : <MonitorUp aria-hidden />}{state.sharing ? 'Dừng chia sẻ' : 'Chia sẻ màn hình'}
        </Button>
        <span className="ml-auto"><RecordingState status={status} micOn={state.micOn} /></span>
      </div>
      {screens.length > 0 && !state.sharing && (
        <div role="group" aria-label="Chọn màn hình để chia sẻ" className="flex flex-wrap items-center gap-2 rounded-md bg-muted p-3 text-sm">
          <span className="mr-1">Mọi người sẽ thấy cả màn hình bạn chọn:</span>
          {screens.map((screen, index) => (
            <Button key={screen.screenId} size="sm" variant="outline" onClick={() => choose(screen)}>
              Màn hình {index + 1}{screen.primary && ' (chính)'}, {screen.width}×{screen.height}
            </Button>
          ))}
          <Button size="sm" variant="ghost" onClick={() => setScreens([])}>Hủy</Button>
        </div>
      )}
      {unsupported && <p role="status" className="text-sm font-medium">Không tìm thấy màn hình để chia sẻ trên máy này.</p>}
      {state.notice && <p role="status" className="text-sm font-medium">{state.notice}</p>}
    </div>
  )
}

/** Giọng của tôi có đang được ghi vào phiên âm không. */
function RecordingState({ status, micOn }: { status: MeetingStatus; micOn: boolean }) {
  const mic = useStore(recording)
  const muted = 'text-sm text-muted-foreground'
  if (status === 'SCHEDULED') return <span className={muted}>Chưa ghi âm</span>
  if (status === 'PAUSED' || mic.paused) return <span className={muted}>Tạm dừng ghi</span>
  if (mic.sending) return micOn ? <SendingLevel /> : <span className={muted}>Mic tắt, không ghi giọng bạn</span>
  if (mic.busy) return <span className={muted}>Đang mở micro…</span>
  return <span className="flex items-center gap-2 text-sm text-warning">
    {mic.notice || 'Chưa ghi giọng của bạn.'}
    <Button size="sm" variant="outline" onClick={resumeRecording}><RotateCcw aria-hidden />Ghi lại</Button>
  </span>
}
