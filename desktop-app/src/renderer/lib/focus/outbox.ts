import { z } from 'zod'
import { ApiError } from '@/lib/api/errors'
import { raiseWarningSchema, type RaiseWarningBody, type WarningDto } from '@/lib/api/focus'

// WarningOutbox (mục "Đồng hồ và mất mạng" của focus-engine.md, UC-FOCUS-02 E3, UC-FOCUS-04): gửi cảnh báo và mốc kết
// thúc theo thứ tự, mất mạng thì giữ lại và gửi lại với cùng `clientEventId`. Bản chép ở localStorage chỉ có trường gửi
// lên server và các mã đi kèm, không có tên cửa sổ; để app tắt đột ngột vẫn gửi được và không có cảnh báo nào bị treo.

const STORAGE_KEY = 'meetmate.focus.outbox'
/** focus-service nhận cảnh báo tới 5 phút sau khi cuộc họp kết thúc (UC-FOCUS-04 A3). */
const LATE_WINDOW_MS = 5 * 60_000
const RETRY_DELAYS_MS = [5_000, 10_000, 20_000, 30_000]
/** Nhịp ghi `aliveAt` xuống localStorage. */
const ALIVE_SAVE_MS = 10_000

const itemSchema = z.strictObject({
  sessionId: z.string(),
  /** Có khi server đã nhận cảnh báo. */
  warningId: z.string().nullable(),
  warning: raiseWarningSchema,
  /** Lần cuối còn thấy tín hiệu, epoch ms: mốc kết thúc khi app tắt đột ngột. */
  aliveAt: z.number(),
})
type Item = z.infer<typeof itemSchema>
const savedSchema = z.strictObject({ userId: z.string(), items: z.array(itemSchema) })

export type WarningSaved = { type: 'RECORDED' | 'ENDED'; meetingId: string }

export interface WarningOutboxDeps {
  raise(sessionId: string, body: RaiseWarningBody): Promise<WarningDto>
  end(warningId: string, endedAt: string): Promise<WarningDto>
  /** Server đã lưu cảnh báo (`RECORDED`) hoặc mốc kết thúc của nó (`ENDED`). */
  onSaved(event: WarningSaved): void
  storage?: Storage
  now?(): number
}

export interface WarningOutbox {
  /** Sau đăng nhập: nạp phần chưa gửi của người này từ lần chạy trước. Phần của người khác bị xóa. */
  open(userId: string): void
  /** Đăng xuất: ngừng gửi. Phần chưa gửi còn trong localStorage cho lần đăng nhập sau. */
  suspend(): void
  raise(sessionId: string, warning: RaiseWarningBody, at: number): void
  end(clientEventId: string, endedAt: number): void
  /** Các tín hiệu đang cảnh báo vẫn còn đúng ở mốc này. */
  keepAlive(at: number): void
  /** Phiên giám sát vừa đóng: phần chưa gửi còn hạn 5 phút. */
  closeSession(sessionId: string): void
  /** Gửi ngay, ví dụ khi vừa có mạng lại. Xong khi đã gửi hết hoặc gặp lỗi phải chờ. */
  flush(): Promise<void>
}

/** Lỗi 4xx là kết quả cuối, gửi lại không đổi. Trừ hết phiên đăng nhập, quá thời gian chờ và bị giới hạn tần suất. */
function isFinal(error: unknown): boolean {
  return error instanceof ApiError && error.status >= 400 && error.status < 500 && ![401, 408, 429].includes(error.status)
}

const iso = (at: number): string => new Date(at).toISOString()

export function createWarningOutbox(deps: WarningOutboxDeps): WarningOutbox {
  const now = deps.now ?? Date.now
  const storage = deps.storage ?? localStorage
  let userId: string | null = null
  let items: Item[] = []
  /** Hạn gửi của các phiên đã đóng. */
  const deadlines = new Map<string, number>()
  let sending: Promise<void> | null = null
  let timer: ReturnType<typeof setTimeout> | null = null
  let failures = 0
  let savedAliveAt = 0

  function save(): void {
    if (!userId) return
    try {
      if (items.length) storage.setItem(STORAGE_KEY, JSON.stringify({ userId, items }))
      else storage.removeItem(STORAGE_KEY)
    } catch {
      // localStorage đầy hoặc bị chặn: vẫn gửi được trong lần chạy này.
    }
  }

  function load(): Item[] {
    try {
      const parsed = savedSchema.safeParse(JSON.parse(storage.getItem(STORAGE_KEY) ?? 'null'))
      if (parsed.success && parsed.data.userId === userId) return parsed.data.items
      storage.removeItem(STORAGE_KEY)
    } catch {
      // Không đọc được: coi như trống.
    }
    return []
  }

  function remove(item: Item): void {
    items = items.filter((other) => other !== item)
    save()
  }

  function retryLater(): void {
    const delay = RETRY_DELAYS_MS[Math.min(failures, RETRY_DELAYS_MS.length - 1)]
    failures += 1
    timer = setTimeout(() => void flush(), delay)
  }

  /** Gửi một phần còn thiếu của cảnh báo. Đã báo kết thúc thì xong, còn mở thì giữ lại chờ mốc kết thúc. */
  async function send(item: Item): Promise<void> {
    // `endedAt` có thể được đặt trong lúc chờ phản hồi: khi đó lượt sau gửi nốt.
    const { endedAt } = item.warning
    if (item.warningId && endedAt) {
      const { meetingId } = await deps.end(item.warningId, endedAt)
      remove(item)
      deps.onSaved({ type: 'ENDED', meetingId })
      return
    }
    const { warningId, meetingId } = await deps.raise(item.sessionId, { ...item.warning })
    item.warningId = warningId
    if (endedAt) remove(item)
    else save()
    deps.onSaved({ type: 'RECORDED', meetingId })
  }

  async function sendAll(): Promise<void> {
    const owner = userId
    // Nhường một nhịp để `sending` được gán trước khi hàm này có thể xong.
    await Promise.resolve()
    try {
      while (userId !== null && userId === owner) {
        items.filter((item) => now() > (deadlines.get(item.sessionId) ?? Infinity)).forEach(remove)
        const item = items.find(({ warningId, warning }) => warningId === null || warning.endedAt !== undefined)
        if (!item) return
        try {
          await send(item)
          failures = 0
        } catch (error) {
          if (userId !== owner) return
          if (!isFinal(error)) return retryLater()
          remove(item)
        }
      }
    } finally {
      // Ngay khi vòng lặp dừng, để cảnh báo thêm vào sát lúc đó mở lượt gửi mới.
      sending = null
    }
  }

  function flush(): Promise<void> {
    if (timer) clearTimeout(timer)
    timer = null
    sending ??= sendAll()
    return sending
  }

  return {
    flush,

    open(nextUserId) {
      if (userId === nextUserId) return
      userId = nextUserId
      items = load()
      if (!items.length) return
      for (const item of items) {
        // Engine theo dõi tín hiệu này không còn: kết thúc ở lần cuối còn thấy nó.
        item.warning.endedAt ??= iso(Math.max(item.aliveAt, Date.parse(item.warning.startedAt)))
        deadlines.set(item.sessionId, now() + LATE_WINDOW_MS)
      }
      save()
      void flush()
    },

    suspend() {
      userId = null
      items = []
      deadlines.clear()
      failures = 0
      if (timer) clearTimeout(timer)
      timer = null
    },

    raise(sessionId, warning, at) {
      // Vào lại phòng thì phiên cũ chạy tiếp, không còn hạn gửi muộn.
      deadlines.delete(sessionId)
      items.push({ sessionId, warningId: null, warning, aliveAt: at })
      save()
      void flush()
    },

    end(clientEventId, endedAt) {
      const item = items.find(({ warning }) => warning.clientEventId === clientEventId)
      // Server đã từ chối cảnh báo này.
      if (!item || item.warning.endedAt) return
      item.warning.endedAt = iso(endedAt)
      save()
      void flush()
    },

    keepAlive(at) {
      const open = items.filter(({ warning }) => !warning.endedAt)
      for (const item of open) item.aliveAt = at
      if (!open.length || Math.abs(at - savedAliveAt) < ALIVE_SAVE_MS) return
      savedAliveAt = at
      save()
    },

    closeSession(sessionId) {
      deadlines.set(sessionId, now() + LATE_WINDOW_MS)
    },
  }
}
