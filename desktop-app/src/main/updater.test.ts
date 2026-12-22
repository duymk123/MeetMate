import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { startUpdater, type UpdaterDeps } from './updater'

const HOUR = 60 * 60 * 1000

function setup(options: { inMeeting?: boolean; agree?: boolean; check?: () => Promise<unknown> } = {}) {
  const state = { inMeeting: options.inMeeting ?? false }
  let downloaded: (version: string) => void = () => {}
  const deps = {
    check: vi.fn(options.check ?? (async () => null)),
    onDownloaded: (listener: (version: string) => void) => { downloaded = listener },
    inMeeting: () => state.inMeeting,
    ask: vi.fn(async () => options.agree ?? true),
    install: vi.fn(),
    warn: vi.fn(),
  } satisfies UpdaterDeps
  const stop = startUpdater(deps)
  return { deps, state, stop, download: (version: string) => downloaded(version) }
}

describe('startUpdater', () => {
  beforeEach(() => { vi.useFakeTimers() })
  afterEach(() => { vi.useRealTimers() })

  it('kiểm lúc khởi động và mỗi 6 giờ, dừng thì thôi', async () => {
    const { deps, stop } = setup()
    expect(deps.check).toHaveBeenCalledTimes(1)
    await vi.advanceTimersByTimeAsync(12 * HOUR)
    expect(deps.check).toHaveBeenCalledTimes(3)
    stop()
    await vi.advanceTimersByTimeAsync(12 * HOUR)
    expect(deps.check).toHaveBeenCalledTimes(3)
  })

  it('không kiểm được thì chỉ ghi log', async () => {
    const { deps, stop } = setup({ check: async () => { throw new Error('404\nchi tiết') } })
    await vi.advanceTimersByTimeAsync(0)
    expect(deps.warn).toHaveBeenCalledWith('Chưa kiểm được bản cập nhật: 404')
    stop()
  })

  it('tải xong lúc rảnh thì hỏi, đồng ý thì cài', async () => {
    const { deps, download, stop } = setup()
    download('0.2.0')
    await vi.advanceTimersByTimeAsync(0)
    expect(deps.ask).toHaveBeenCalledWith('0.2.0')
    expect(deps.install).toHaveBeenCalledOnce()
    stop()
  })

  it('đang họp thì đợi ra khỏi phòng mới hỏi', async () => {
    const { deps, state, download, stop } = setup({ inMeeting: true })
    download('0.2.0')
    await vi.advanceTimersByTimeAsync(10 * 60_000)
    expect(deps.ask).not.toHaveBeenCalled()
    state.inMeeting = false
    await vi.advanceTimersByTimeAsync(60_000)
    expect(deps.install).toHaveBeenCalledOnce()
    stop()
  })

  it('chọn để sau thì không cài và không hỏi lại', async () => {
    const { deps, download, stop } = setup({ agree: false })
    download('0.2.0')
    await vi.advanceTimersByTimeAsync(HOUR)
    expect(deps.ask).toHaveBeenCalledOnce()
    expect(deps.install).not.toHaveBeenCalled()
    stop()
  })
})
