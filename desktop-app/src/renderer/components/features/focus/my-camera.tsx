import { cn } from 'cn'
import { Eye, EyeOff } from 'lucide-react'
import { useEffect, useRef, useState } from 'react'
import { Button } from '@/components/ui/button'
import { focusMonitor, type CameraAttention } from '@/lib/focus/monitor'
import { useStore } from '@/lib/store'

const LABELS: Record<CameraAttention, string> = {
  unknown: 'Đang nhận diện…',
  looking: 'Đang nhìn màn hình',
  S2_ABSENT: 'Không thấy bạn',
  S3_NOT_LOOKING: 'Bạn không nhìn màn hình',
}

/**
 * Ô "Camera của bạn" ở SCR-11 (UC-FOCUS-02 A5): hình từ chính luồng camera đang giám sát, nhãn đổi ngay theo khung hình
 * mới nhất. Chỉ vẽ trên máy này. Ẩn hình thì giám sát vẫn chạy. Camera hỏng thì LiveFocusPanel nói lý do. Họp trong
 * MeetMate (`inApp`) thì luồng này tách với camera của cuộc gọi, nên nói rõ nó không tắt theo.
 */
export function MyCamera({ meetingId, inApp = false }: { meetingId: string; inApp?: boolean }) {
  const state = useStore(focusMonitor.state)
  const [hidden, setHidden] = useState(false)
  if (state.meetingId !== meetingId || !state.camera || state.cameraProblem) return null
  const { attention, cameraStream } = state
  const away = attention === 'S2_ABSENT' || attention === 'S3_NOT_LOOKING'
  return (
    <section aria-labelledby="my-camera-heading"
      className={cn('sticky top-0 z-10 overflow-hidden rounded-lg border-2 bg-card', away ? 'border-destructive' : attention === 'looking' ? 'border-success' : 'border-border')}>
      <h2 id="my-camera-heading" className={inApp ? 'px-3 pt-2 text-sm font-semibold' : 'sr-only'}>{inApp ? 'Camera giám sát' : 'Camera của bạn'}</h2>
      {!hidden && cameraStream && <CameraPicture stream={cameraStream} />}
      <div className="flex items-center gap-2 py-1.5 pr-1.5 pl-3">
        <p className={cn('mr-auto text-sm font-medium', away ? 'text-destructive' : attention === 'looking' ? 'text-success' : 'text-muted-foreground')}>
          {cameraStream ? LABELS[attention] : 'Đang mở camera…'}
        </p>
        <Button size="sm" variant="ghost" onClick={() => setHidden(!hidden)}>
          {hidden ? <Eye aria-hidden /> : <EyeOff aria-hidden />}{hidden ? 'Hiện hình' : 'Ẩn hình'}
        </Button>
      </div>
      <p className="px-3 pb-2.5 text-xs text-muted-foreground">{inApp
        ? 'Chỉ bạn thấy hình này. Tắt camera trong cuộc gọi thì giám sát vẫn chạy. Muốn ngừng, bấm "Tạm dừng giám sát".'
        : 'Chỉ bạn thấy hình này. Người khác chỉ biết camera đang bật.'}</p>
    </section>
  )
}

function CameraPicture({ stream }: { stream: MediaStream }) {
  const video = useRef<HTMLVideoElement>(null)
  useEffect(() => {
    const element = video.current
    if (!element) return
    element.srcObject = stream
    return () => { element.srcObject = null }
  }, [stream])
  return <video ref={video} autoPlay muted playsInline aria-label="Hình camera của bạn" className="aspect-video w-full -scale-x-100 bg-foreground object-cover" />
}
