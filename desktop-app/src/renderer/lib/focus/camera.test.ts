import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { VisionMessage } from '@/workers/focus-vision.worker'
import { CameraError, createCameraWatch, openCamera, type CameraHandlers, type CameraSample } from './camera'

const FACE = { facePresent: true, yaw: 3, pitch: -4 }

/** Camera và worker giả của trình duyệt. */
function fakeBrowser() {
  const track = Object.assign(new EventTarget(), { stop: vi.fn() })
  const stream = { getTracks: () => [track], getVideoTracks: () => [track] }
  const getUserMedia = vi.fn<(constraints: MediaStreamConstraints) => Promise<unknown>>(async () => stream)
  const workers: FakeWorker[] = []
  class FakeWorker {
    onmessage: ((event: { data: unknown }) => void) | null = null
    onerror: (() => void) | null = null
    postMessage = vi.fn()
    terminate = vi.fn()
    constructor(
      readonly url: URL,
      readonly options: WorkerOptions,
    ) {
      workers.push(this)
    }
    emit(data: VisionMessage | object) {
      this.onmessage?.({ data })
    }
  }
  const readable = { kind: 'frames' }
  const processors: object[] = []
  vi.stubGlobal('Worker', FakeWorker)
  vi.stubGlobal('MediaStreamTrackProcessor', class {
    readable = readable
    constructor(init: object) {
      processors.push(init)
    }
  })
  vi.stubGlobal('navigator', { mediaDevices: Object.assign(new EventTarget(), { getUserMedia }) })
  return { track, getUserMedia, workers, processors, readable }
}

const handlers = () => ({ onSample: vi.fn<CameraHandlers['onSample']>(), onFailed: vi.fn<CameraHandlers['onFailed']>() })

afterEach(() => {
  vi.unstubAllGlobals()
})

describe('openCamera', () => {
  it('xin camera 640x480 không kèm mic, chuyển hẳn luồng khung hình sang worker', async () => {
    const { track, getUserMedia, workers, processors, readable } = fakeBrowser()
    const { onSample, onFailed } = handlers()
    const close = await openCamera({ onSample, onFailed })
    expect(getUserMedia).toHaveBeenCalledWith({
      audio: false,
      video: expect.objectContaining({ width: { ideal: 640 }, height: { ideal: 480 } }),
    })
    expect(processors).toEqual([{ track, maxBufferSize: 1 }])
    const [worker] = workers
    expect(worker!.options).toEqual({ type: 'module' })
    expect(worker!.postMessage).toHaveBeenCalledWith({ frames: readable }, [readable])

    worker!.emit({ type: 'sample', at: 5, ...FACE })
    expect(onSample).toHaveBeenCalledWith({ at: 5, ...FACE })
    close()
    expect(track.stop).toHaveBeenCalled()
    expect(worker!.terminate).toHaveBeenCalled()
    worker!.emit({ type: 'sample', at: 6, ...FACE })
    expect(onSample).toHaveBeenCalledTimes(1)
    expect(onFailed).not.toHaveBeenCalled()
  })

  it('đang trong cuộc gọi thì xin đúng cỡ hình của cuộc gọi', async () => {
    const { getUserMedia } = fakeBrowser()
    await openCamera(handlers(), true)
    expect(getUserMedia).toHaveBeenCalledWith({ audio: false, video: { width: { ideal: 960 }, height: { ideal: 540 }, frameRate: { ideal: 25 } } })
  })

  it.each([
    ['NotAllowedError', 'PERMISSION_DENIED'],
    ['NotFoundError', 'NOT_FOUND'],
    ['OverconstrainedError', 'NOT_FOUND'],
    ['NotReadableError', 'IN_USE'],
  ])('%s là %s', async (name, problem) => {
    const { getUserMedia, workers } = fakeBrowser()
    getUserMedia.mockRejectedValue(new DOMException('x', name))
    await expect(openCamera(handlers())).rejects.toMatchObject({ problem })
    expect(workers).toEqual([])
  })

  it('máy không có camera hoặc chạy ngoài trình duyệt', async () => {
    vi.stubGlobal('navigator', {})
    await expect(openCamera(handlers())).rejects.toMatchObject({ problem: 'NOT_FOUND' })
  })

  it('không dựng được worker thì tắt camera', async () => {
    const { track } = fakeBrowser()
    vi.stubGlobal('Worker', class {
      constructor() {
        throw new Error('CSP')
      }
    })
    await expect(openCamera(handlers())).rejects.toMatchObject({ problem: 'VISION_FAILED' })
    expect(track.stop).toHaveBeenCalled()
  })

  it.each<[string, string, (browser: ReturnType<typeof fakeBrowser>) => void]>([
    ['worker báo không nhận diện được', 'VISION_FAILED', ({ workers }) => workers[0]!.emit({ type: 'failed' })],
    ['worker hỏng', 'VISION_FAILED', ({ workers }) => workers[0]!.onerror?.()],
    ['camera bị rút', 'NO_FRAMES', ({ track }) => track.dispatchEvent(new Event('ended'))],
  ])('%s: tắt camera, báo một lần', async (_, problem, breakIt) => {
    const browser = fakeBrowser()
    const { onSample, onFailed } = handlers()
    await openCamera({ onSample, onFailed })
    breakIt(browser)
    breakIt(browser)
    expect(onFailed.mock.calls).toEqual([[problem]])
    expect(browser.track.stop).toHaveBeenCalled()
    expect(browser.workers[0]!.terminate).toHaveBeenCalled()
  })
})

describe('createCameraWatch', () => {
  const T0 = Date.parse('2026-12-21T03:00:00Z')
  let devices: EventTarget

  beforeEach(() => {
    vi.useFakeTimers({ now: T0 })
    devices = new EventTarget()
    vi.stubGlobal('navigator', { mediaDevices: devices })
  })
  afterEach(() => {
    vi.useRealTimers()
  })

  function setup() {
    const opened: { handlers: CameraHandlers; close: ReturnType<typeof vi.fn> }[] = []
    const open = vi.fn(async (given: CameraHandlers) => {
      const close = vi.fn()
      opened.push({ handlers: given, close })
      return close as () => void
    })
    const watch = createCameraWatch(open)
    /** Chạy `seconds` giây, mỗi giây một nhịp như FocusMonitor; `face` thì camera đang gửi hình. */
    const run = async (seconds: number, face?: Partial<CameraSample>) => {
      for (let i = 0; i < seconds; i++) {
        await vi.advanceTimersByTimeAsync(1_000)
        if (face) opened.at(-1)!.handlers.onSample({ at: Date.now(), ...FACE, ...face })
        watch.tick()
      }
    }
    return { open, opened, watch, run }
  }
  const denied = new CameraError('PERMISSION_DENIED')

  it('bật, trả mẫu mới nhất, tắt thì đóng camera và bỏ mẫu cũ', async () => {
    const { open, opened, watch, run } = setup()
    watch.start()
    watch.start()
    expect(open).toHaveBeenCalledTimes(1)
    expect(watch.sample()).toBeNull()
    await run(20, { yaw: 12 })
    expect(watch.sample()).toEqual({ at: T0 + 20_000, facePresent: true, yaw: 12, pitch: -4 })
    expect(watch.problem()).toBeNull()
    watch.stop()
    expect(opened[0]!.close).toHaveBeenCalledTimes(1)
    expect(watch.sample()).toBeNull()
    // Mẫu về muộn của lượt đã tắt không được tính.
    opened[0]!.handlers.onSample({ at: 1, ...FACE })
    expect(watch.sample()).toBeNull()
    await run(60)
    expect(open).toHaveBeenCalledTimes(1)
    watch.start()
    expect(open).toHaveBeenCalledTimes(2)
  })

  it('tắt trong lúc camera còn đang mở: mở xong thì đóng ngay', async () => {
    const { opened, watch } = setup()
    watch.start()
    watch.stop()
    await vi.advanceTimersByTimeAsync(0)
    expect(opened[0]!.close).toHaveBeenCalledTimes(1)
  })

  it('không có quyền: giữ lý do, thử lại sau mỗi 30 giây, có hình lại mới coi là chạy', async () => {
    const { open, watch, run } = setup()
    open.mockRejectedValueOnce(denied).mockRejectedValueOnce(denied)
    watch.start()
    await run(29)
    expect(watch.problem()).toBe('PERMISSION_DENIED')
    expect(open).toHaveBeenCalledTimes(1)
    await run(1)
    expect(open).toHaveBeenCalledTimes(2)
    await run(30)
    expect(open).toHaveBeenCalledTimes(3)
    expect(watch.problem()).toBe('PERMISSION_DENIED')
    await run(1, {})
    expect(watch.problem()).toBeNull()
  })

  it('bấm thử lại hoặc cắm camera thì mở ngay, đang chạy tốt thì cắm thêm không ảnh hưởng', async () => {
    const { open, watch, run } = setup()
    open.mockRejectedValueOnce(new CameraError('NOT_FOUND')).mockRejectedValueOnce(new CameraError('NOT_FOUND'))
    watch.start()
    await run(2)
    await watch.retry()
    expect(open).toHaveBeenCalledTimes(2)
    expect(watch.problem()).toBe('NOT_FOUND')
    devices.dispatchEvent(new Event('devicechange'))
    await run(1, {})
    expect(open).toHaveBeenCalledTimes(3)
    expect(watch.problem()).toBeNull()
    devices.dispatchEvent(new Event('devicechange'))
    expect(open).toHaveBeenCalledTimes(3)
    watch.stop()
    await watch.retry()
    devices.dispatchEvent(new Event('devicechange'))
    expect(open).toHaveBeenCalledTimes(3)
  })

  it('đã tắt lúc camera đang hỏng: không tự mở lại khi tới hẹn hay khi cắm camera', async () => {
    const { open, watch, run } = setup()
    open.mockRejectedValueOnce(denied)
    watch.start()
    await run(1)
    expect(watch.problem()).toBe('PERMISSION_DENIED')
    watch.stop()
    devices.dispatchEvent(new Event('devicechange'))
    await run(60)
    expect(open).toHaveBeenCalledTimes(1)
  })

  it('không có hình quá 10 giây: đóng camera, báo NO_FRAMES rồi thử lại', async () => {
    const { open, opened, watch, run } = setup()
    watch.start()
    await run(5, {})
    await run(10)
    expect(watch.problem()).toBeNull()
    await run(1)
    expect(watch.problem()).toBe('NO_FRAMES')
    expect(watch.sample()).toBeNull()
    expect(opened[0]!.close).toHaveBeenCalledTimes(1)
    await run(30)
    expect(open).toHaveBeenCalledTimes(2)
  })

  it('camera hỏng giữa chừng thì báo ngay', async () => {
    const { opened, watch, run } = setup()
    watch.start()
    await run(3, {})
    opened[0]!.handlers.onFailed('NO_FRAMES')
    expect(watch.problem()).toBe('NO_FRAMES')
    expect(watch.sample()).toBeNull()
  })

  it('máy vừa thức dậy: chờ hình mới, không báo hỏng', async () => {
    const { open, watch, run } = setup()
    watch.start()
    await run(5, {})
    vi.setSystemTime(Date.now() + 3_600_000)
    await run(9)
    expect(watch.problem()).toBeNull()
    expect(open).toHaveBeenCalledTimes(1)
  })
})
