// WindowWatcher và IdleWatcher của focus-engine.md: mỗi 2 giây đọc cửa sổ đang mở, phân loại, đọc thời gian không thao
// tác, gửi hai mẫu cho renderer. Chỉ chạy giữa `focus:start` và `focus:stop`. Không giữ và không ghi log tiêu đề cửa sổ,
// tên tiến trình (BR-FOCUS-01, P13).

import type { FocusStartParams, ForegroundSample, IdleSample } from '../../shared/ipc'
import { createAppClassifier, UNKNOWN_APP, UNLISTED_APP, type AppClassifier, type ForegroundReader } from './app-classifier'
import type { CatalogStore } from './catalog-store'

export const SAMPLE_INTERVAL_MS = 2_000

export interface FocusMonitorDeps {
  catalog: CatalogStore
  /** Nạp module đọc cửa sổ, một lần. `null` khi máy không dùng được: mọi mẫu là UNKNOWN. */
  loadReader(): Promise<ForegroundReader | null>
  /** `powerMonitor.getSystemIdleTime()`. */
  idleSeconds(): number
  emitForeground(sample: ForegroundSample): void
  emitIdle(sample: IdleSample): void
  warn(message: string): void
  now?(): number
}

export interface FocusMonitor {
  /** `false` khi chưa có danh mục đúng phiên bản. Đang chạy thì chạy lại với tham số mới. */
  start(params: FocusStartParams): Promise<boolean>
  stop(): void
  /** Sự kiện `lock-screen`, `unlock-screen` của powerMonitor. */
  setLocked(locked: boolean): void
}

export function createFocusMonitor(deps: FocusMonitorDeps): FocusMonitor {
  const now = deps.now ?? Date.now
  let timer: ReturnType<typeof setInterval> | null = null
  let reader: Promise<ForegroundReader | null> | null = null
  let locked = false
  /** Tăng mỗi lần start, stop: `start` còn đang chờ đọc file thì bỏ. */
  let run = 0

  function classify(read: ForegroundReader | null, classifier: AppClassifier) {
    if (locked) return UNLISTED_APP
    if (!read) return UNKNOWN_APP
    try {
      return classifier(read())
    } catch {
      return UNKNOWN_APP
    }
  }

  function stop(): void {
    run += 1
    if (timer) clearInterval(timer)
    timer = null
  }

  return {
    stop,

    setLocked(value) {
      locked = value
    },

    async start({ catalogVersion, appExceptions }) {
      stop()
      const started = run
      const catalog = await deps.catalog.load()
      if (catalog?.catalogVersion !== catalogVersion) return false
      reader ??= deps.loadReader().catch(() => {
        deps.warn('Không nạp được module đọc cửa sổ')
        return null
      })
      const read = await reader
      if (started !== run) return true
      const classifier = createAppClassifier(catalog.items, appExceptions)
      const sample = (): void => {
        const at = now()
        deps.emitForeground({ at, ...classify(read, classifier) })
        deps.emitIdle({ at, idleSeconds: deps.idleSeconds(), locked })
      }
      sample()
      timer = setInterval(sample, SAMPLE_INTERVAL_MS)
      return true
    },
  }
}
