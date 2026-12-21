import { FaceLandmarker } from '@mediapipe/tasks-vision'
import wasmLoaderUrl from '@mediapipe/tasks-vision/vision_wasm_module_internal.js?url'
import wasmBinaryUrl from '@mediapipe/tasks-vision/vision_wasm_module_internal.wasm?url'
import { headPose, type HeadPose } from '@/lib/focus/head-pose'
import modelUrl from '../../../resources/face_landmarker.task?url'

// Tìm khuôn mặt trên khung hình camera (UC-FOCUS-02 bước 5). Khung hình chỉ ở trong worker, bỏ ngay sau khi xử lý:
// không ghi ra đĩa, không gửi về trang, không gửi ra mạng (BR-FOCUS-01, P14). CSP không áp dụng trong worker chạy từ
// file://, main chặn yêu cầu mạng thay (isAllowedRequest). Một worker chỉ nạp được MediaPipe một lần; tắt camera thì
// bên gọi bỏ worker.

/** Luồng khung hình của camera, chuyển hẳn sang worker. */
export type VisionRequest = { frames: ReadableStream<VideoFrame> }
/** `at`: lúc xử lý khung hình, epoch ms theo đồng hồ máy. `failed`: không nạp được MediaPipe hoặc lỗi lúc xử lý. */
export type VisionMessage = ({ type: 'sample'; at: number } & HeadPose) | { type: 'failed' }

/** Hai khung mỗi giây. Khung đến trong lúc chờ bị luồng camera bỏ. */
const FRAME_INTERVAL_MS = 500

const send = (message: VisionMessage): void => self.postMessage(message)
const absolute = (url: string): string => new URL(url, import.meta.url).href

async function watch(frames: ReadableStream<VideoFrame>): Promise<void> {
  const landmarker = await FaceLandmarker.createFromOptions(
    { wasmLoaderPath: absolute(wasmLoaderUrl), wasmBinaryPath: absolute(wasmBinaryUrl) },
    {
      baseOptions: { modelAssetPath: absolute(modelUrl), delegate: 'CPU' },
      runningMode: 'IMAGE',
      numFaces: 1,
      minFaceDetectionConfidence: 0.5,
      minFacePresenceConfidence: 0.5,
      outputFacialTransformationMatrixes: true,
    },
  )
  const reader = frames.getReader()
  for (;;) {
    const { value: frame, done } = await reader.read()
    if (done) return
    const startedAt = performance.now()
    let matrix: ArrayLike<number> | undefined
    try {
      matrix = landmarker.detect(frame).facialTransformationMatrixes[0]?.data
    } finally {
      frame.close()
    }
    send({ type: 'sample', at: Date.now(), ...headPose(matrix) })
    await new Promise((resolve) => setTimeout(resolve, FRAME_INTERVAL_MS - (performance.now() - startedAt)))
  }
}

self.onmessage = (event: MessageEvent<VisionRequest>): void => {
  watch(event.data.frames).catch(() => send({ type: 'failed' }))
}
