import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { AppCatalogParams, ForegroundSample, IdleSample } from '../../shared/ipc'
import type { ForegroundReader, ForegroundWindow } from './app-classifier'
import { createFocusMonitor } from './focus-monitor'

const T0 = Date.parse('2026-12-20T03:00:00Z')
const CATALOG: AppCatalogParams = {
  catalogVersion: 7,
  items: [{ itemKey: 'youtube', category: 'VIDEO', processNames: [], windowTitleKeywords: ['YouTube'] }],
}
const PARAMS = { sessionId: '0d6f2a1c-5b1e-4c2a-9f1e-2b7f6c0d9a11', catalogVersion: 7, appExceptions: [] }
const YOUTUBE: ForegroundWindow = { own: false, processName: 'chrome.exe', title: 'Phim bí mật - YouTube' }

function setup(options: { reader?: ForegroundReader | null; loadError?: boolean } = {}) {
  const foreground: ForegroundSample[] = []
  const idle: IdleSample[] = []
  const reader = options.reader === undefined ? vi.fn<ForegroundReader>(() => YOUTUBE) : options.reader
  const catalog = { load: vi.fn(async (): Promise<AppCatalogParams | null> => CATALOG), save: vi.fn(async () => undefined) }
  const warn = vi.fn()
  const loadReader = vi.fn(async () => {
    if (options.loadError) throw new Error('Phim bí mật')
    return reader
  })
  const monitor = createFocusMonitor({
    catalog,
    loadReader,
    idleSeconds: () => 12,
    emitForeground: (sample) => foreground.push(sample),
    emitIdle: (sample) => idle.push(sample),
    warn,
  })
  return { monitor, foreground, idle, reader, catalog, warn, loadReader }
}

beforeEach(() => {
  vi.useFakeTimers({ now: T0 })
})

afterEach(() => {
  vi.useRealTimers()
})

describe('createFocusMonitor', () => {
  it('gửi hai mẫu ngay khi bắt đầu rồi mỗi 2 giây, không có tiêu đề và tên tiến trình', async () => {
    const { monitor, foreground, idle } = setup()
    expect(await monitor.start(PARAMS)).toBe(true)
    expect(foreground).toEqual([
      { at: T0, kind: 'RESTRICTED', category: 'VIDEO', itemKey: 'youtube', matchedBy: 'TITLE' },
    ])
    expect(idle).toEqual([{ at: T0, idleSeconds: 12, locked: false }])
    vi.advanceTimersByTime(4_000)
    expect(foreground.map((sample) => sample.at)).toEqual([T0, T0 + 2_000, T0 + 4_000])
    expect(JSON.stringify(foreground)).not.toMatch(/chrome|bí mật/)
  })

  it('stop thì ngừng đọc cửa sổ; start lại không chạy hai lượt cùng lúc', async () => {
    const { monitor, foreground, reader, loadReader } = setup()
    await monitor.start(PARAMS)
    await monitor.start(PARAMS)
    foreground.length = 0
    vi.advanceTimersByTime(2_000)
    expect(foreground).toHaveLength(1)
    monitor.stop()
    vi.mocked(reader!).mockClear()
    vi.advanceTimersByTime(60_000)
    expect(reader).not.toHaveBeenCalled()
    expect(loadReader).toHaveBeenCalledTimes(1)
  })

  it('stop trong lúc start còn chờ thì không chạy', async () => {
    const { monitor, foreground } = setup()
    const starting = monitor.start(PARAMS)
    monitor.stop()
    await starting
    vi.advanceTimersByTime(10_000)
    expect(foreground).toEqual([])
  })

  it('chưa có danh mục hoặc khác phiên bản thì không chạy, trả false', async () => {
    const { monitor, catalog, foreground } = setup()
    expect(await monitor.start({ ...PARAMS, catalogVersion: 8 })).toBe(false)
    catalog.load.mockResolvedValue(null)
    expect(await monitor.start(PARAMS)).toBe(false)
    vi.advanceTimersByTime(10_000)
    expect(foreground).toEqual([])
  })

  it('màn hình khóa thì không đọc cửa sổ, vẫn đếm thời gian không thao tác', async () => {
    const { monitor, foreground, idle, reader } = setup()
    monitor.setLocked(true)
    await monitor.start(PARAMS)
    expect(foreground[0]).toMatchObject({ kind: 'UNLISTED', itemKey: null })
    expect(idle[0]).toMatchObject({ idleSeconds: 12, locked: true })
    expect(reader).not.toHaveBeenCalled()
    monitor.setLocked(false)
    vi.advanceTimersByTime(2_000)
    expect(foreground[1]).toMatchObject({ kind: 'RESTRICTED' })
  })

  it('không nạp được module hoặc đọc lỗi thì gửi UNKNOWN, cảnh báo không kèm nội dung lỗi', async () => {
    const missing = setup({ loadError: true })
    expect(await missing.monitor.start(PARAMS)).toBe(true)
    expect(missing.foreground[0]).toMatchObject({ kind: 'UNKNOWN' })
    expect(missing.idle).toHaveLength(1)
    expect(missing.warn).toHaveBeenCalledTimes(1)
    expect(JSON.stringify(missing.warn.mock.calls)).not.toContain('bí mật')

    const broken = setup({
      reader: () => {
        throw new Error('lỗi')
      },
    })
    await broken.monitor.start(PARAMS)
    expect(broken.foreground[0]).toMatchObject({ kind: 'UNKNOWN' })
    const otherSystem = setup({ reader: null })
    await otherSystem.monitor.start(PARAMS)
    expect(otherSystem.foreground[0]).toMatchObject({ kind: 'UNKNOWN' })
  })
})
