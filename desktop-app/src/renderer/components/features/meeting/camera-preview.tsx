import { useEffect, useRef, useState } from 'react'

/** Ô xem trước camera ở phòng chờ (UC-MEET-05 bước 1). Hình chỉ hiện trên máy, tắt camera khi rời màn hình. */
export function CameraPreview() {
  const video = useRef<HTMLVideoElement>(null)
  const [failed, setFailed] = useState(false)
  useEffect(() => {
    let stream: MediaStream | undefined
    let closed = false
    const stop = () => stream?.getTracks().forEach((track) => track.stop())
    const request = navigator.mediaDevices?.getUserMedia({ video: { width: { ideal: 640 } }, audio: false })
    if (!request) {
      queueMicrotask(() => { if (!closed) setFailed(true) })
      return () => { closed = true }
    }
    request.then((opened) => {
      stream = opened
      if (closed) return stop()
      if (video.current) video.current.srcObject = opened
    }).catch(() => { if (!closed) setFailed(true) })
    return () => { closed = true; stop() }
  }, [])
  if (failed) return <p role="alert" className="rounded-md bg-warning/10 p-3 text-sm">
    Không mở được camera. Kiểm tra Cài đặt Windows, mục Quyền riêng tư, Camera. Bạn vẫn vào phòng được, phần giám sát bằng camera sẽ tắt.
  </p>
  return <figure className="space-y-2">
    <video ref={video} autoPlay muted playsInline aria-label="Xem trước camera" className="aspect-video w-full -scale-x-100 rounded-md bg-foreground object-cover" />
    <figcaption className="text-sm text-muted-foreground">Chỉ bạn thấy hình này. MeetMate không lưu và không gửi hình đi.</figcaption>
  </figure>
}
