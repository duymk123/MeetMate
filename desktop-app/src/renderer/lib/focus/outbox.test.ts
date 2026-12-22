import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { ApiError } from '@/lib/api/errors'
import type { RaiseWarningBody, WarningDto } from '@/lib/api/focus'
import { createWarningOutbox, type WarningSaved } from './outbox'

const T0 = Date.parse('2026-12-20T03:00:00Z')
const iso = (seconds: number): string => new Date(T0 + seconds * 1000).toISOString()
const KEY = 'meetmate.focus.outbox'

const offline = new ApiError({ code: 'NETWORK_ERROR', status: 0 })
const notFound = new ApiError({ code: 'NOT_FOUND', status: 404 })

function warning(id: string, startedAt = 0): RaiseWarningBody {
  return {
    clientEventId: id,
    signal: 'S1_OFF_MEETING_APP',
    appCategory: 'VIDEO',
    catalogItemKey: 'youtube',
    startedAt: iso(startedAt),
    confidence: 0.85,
  }
}

function setup() {
  const raise = vi.fn<(sessionId: string, body: RaiseWarningBody) => Promise<WarningDto>>(
    async (_, body) => ({ warningId: `w-${body.clientEventId}`, meetingId: 'm-1' }) as WarningDto,
  )
  const end = vi.fn<(warningId: string, endedAt: string) => Promise<WarningDto>>(
    async (warningId) => ({ warningId, meetingId: 'm-1' }) as WarningDto,
  )
  const saved: WarningSaved[] = []
  const outbox = createWarningOutbox({ raise, end, onSaved: (event) => saved.push(event) })
  return { outbox, raise, end, saved }
}
const settle = () => vi.advanceTimersByTimeAsync(0)

beforeEach(() => {
  vi.useFakeTimers({ now: T0 })
})

afterEach(() => {
  vi.useRealTimers()
  localStorage.clear()
})

it('gửi cảnh báo, rồi mốc kết thúc bằng PATCH; xong thì không còn gì trên máy', async () => {
  const { outbox, raise, end, saved } = setup()
  outbox.open('u-1')
  outbox.raise('s-1', warning('a'), T0)
  await settle()
  expect(raise).toHaveBeenCalledWith('s-1', warning('a'))
  expect(saved).toEqual([{ type: 'RECORDED', meetingId: 'm-1' }])
  expect(localStorage.getItem(KEY)).toContain('w-a')
  outbox.end('a', T0 + 30_000)
  await settle()
  expect(end).toHaveBeenCalledWith('w-a', iso(30))
  expect(saved.at(-1)).toEqual({ type: 'ENDED', meetingId: 'm-1' })
  expect(localStorage.getItem(KEY)).toBeNull()
  expect(raise).toHaveBeenCalledTimes(1)
})

it('mất mạng thì giữ lại, tín hiệu hết trước khi gửi được thì gửi một lần kèm endedAt, đúng thứ tự', async () => {
  const { outbox, raise, end } = setup()
  raise.mockRejectedValue(offline)
  outbox.open('u-1')
  outbox.raise('s-1', warning('a'), T0)
  await settle()
  outbox.end('a', T0 + 30_000)
  outbox.raise('s-1', warning('b', 60), T0 + 60_000)
  await settle()
  raise.mockClear()
  raise.mockImplementation(async (_, body) => ({ warningId: `w-${body.clientEventId}`, meetingId: 'm-1' }) as WarningDto)
  await vi.advanceTimersByTimeAsync(30_000)
  expect(raise.mock.calls.map(([, body]) => body)).toEqual([{ ...warning('a'), endedAt: iso(30) }, warning('b', 60)])
  expect(end).not.toHaveBeenCalled()
})

it('đã có mốc kết thúc thì không đổi nữa dù chưa gửi được', async () => {
  const { outbox, end } = setup()
  outbox.open('u-1')
  outbox.raise('s-1', warning('a'), T0)
  await settle()
  end.mockRejectedValueOnce(offline)
  outbox.end('a', T0 + 30_000)
  await settle()
  outbox.end('a', T0 + 40_000)
  await vi.advanceTimersByTimeAsync(5_000)
  expect(end.mock.calls.map(([, endedAt]) => endedAt)).toEqual([iso(30), iso(30)])
})

it('thử lại giãn dần tới 30 giây; có mạng lại thì flush gửi ngay', async () => {
  const { outbox, raise } = setup()
  raise.mockRejectedValue(offline)
  outbox.open('u-1')
  outbox.raise('s-1', warning('a'), T0)
  await vi.advanceTimersByTimeAsync(5_000 + 10_000 + 20_000 + 30_000 + 30_000)
  expect(raise).toHaveBeenCalledTimes(6)
  raise.mockResolvedValue({ warningId: 'w-a', meetingId: 'm-1' } as WarningDto)
  await outbox.flush()
  expect(raise).toHaveBeenCalledTimes(7)
  await vi.advanceTimersByTimeAsync(60_000)
  expect(raise).toHaveBeenCalledTimes(7)
})

it('tín hiệu hết trong lúc chờ phản hồi của cảnh báo thì vẫn gửi mốc kết thúc', async () => {
  const { outbox, raise, end } = setup()
  let answer: (warning: WarningDto) => void = () => undefined
  raise.mockImplementation(() => new Promise((resolve) => (answer = resolve)))
  outbox.open('u-1')
  outbox.raise('s-1', warning('a'), T0)
  await settle()
  outbox.end('a', T0 + 5_000)
  answer({ warningId: 'w-a', meetingId: 'm-1' } as WarningDto)
  await settle()
  expect(end).toHaveBeenCalledWith('w-a', iso(5))
})

it.each([
  ['404', notFound],
  ['409', new ApiError({ code: 'INVALID_STATE', status: 409 })],
  ['400', new ApiError({ code: 'SIGNAL_NOT_ENABLED', status: 400 })],
])('server trả %s là kết quả cuối: bỏ cảnh báo đó, gửi tiếp cảnh báo sau', async (_, error) => {
  const { outbox, raise, end, saved } = setup()
  raise.mockRejectedValueOnce(error)
  outbox.open('u-1')
  outbox.raise('s-1', warning('a'), T0)
  outbox.raise('s-1', warning('b'), T0)
  await settle()
  outbox.end('a', T0 + 5_000)
  await settle()
  expect(raise).toHaveBeenCalledTimes(2)
  expect(end).not.toHaveBeenCalled()
  expect(saved).toHaveLength(1)
})

it('bị giới hạn tần suất thì không bỏ cảnh báo', async () => {
  const { outbox, raise } = setup()
  raise.mockRejectedValueOnce(new ApiError({ code: 'RATE_LIMITED', status: 429 }))
  outbox.open('u-1')
  outbox.raise('s-1', warning('a'), T0)
  await vi.advanceTimersByTimeAsync(5_000)
  expect(raise).toHaveBeenCalledTimes(2)
})

it('phiên đóng quá 5 phút mà chưa gửi được thì bỏ; vào lại phòng thì hết hạn đó', async () => {
  const { outbox, raise } = setup()
  raise.mockRejectedValue(offline)
  outbox.open('u-1')
  outbox.raise('s-1', warning('a'), T0)
  outbox.closeSession('s-1')
  await vi.advanceTimersByTimeAsync(4 * 60_000)
  expect(localStorage.getItem(KEY)).toContain('youtube')
  await vi.advanceTimersByTimeAsync(2 * 60_000)
  expect(localStorage.getItem(KEY)).toBeNull()

  raise.mockClear()
  outbox.raise('s-1', warning('b'), T0)
  await vi.advanceTimersByTimeAsync(10 * 60_000)
  expect(localStorage.getItem(KEY)).toContain('"b"')
})

it('app tắt đột ngột: lần sau kết thúc cảnh báo còn mở ở lần cuối còn thấy tín hiệu', async () => {
  const before = setup()
  before.outbox.open('u-1')
  before.outbox.raise('s-1', warning('sent'), T0)
  await settle()
  before.raise.mockRejectedValue(offline)
  before.outbox.raise('s-1', warning('unsent'), T0)
  before.outbox.keepAlive(T0 + 20_000)
  before.outbox.keepAlive(T0 + 21_000)

  vi.setSystemTime(T0 + 120_000)
  const after = setup()
  after.outbox.open('u-1')
  await settle()
  expect(after.end).toHaveBeenCalledWith('w-sent', iso(20))
  expect(after.raise).toHaveBeenCalledWith('s-1', { ...warning('unsent'), endedAt: iso(20) })
  expect(localStorage.getItem(KEY)).toBeNull()
})

it('đăng xuất thì ngừng gửi; người khác đăng nhập thì phần của người trước bị xóa', async () => {
  const { outbox, raise } = setup()
  raise.mockRejectedValue(offline)
  outbox.open('u-1')
  outbox.raise('s-1', warning('a'), T0)
  await settle()
  outbox.suspend()
  raise.mockClear()
  await vi.advanceTimersByTimeAsync(60_000)
  expect(raise).not.toHaveBeenCalled()
  expect(localStorage.getItem(KEY)).toContain('u-1')
  outbox.open('u-2')
  await settle()
  expect(raise).not.toHaveBeenCalled()
  expect(localStorage.getItem(KEY)).toBeNull()
})

it('dữ liệu hỏng trong localStorage thì bỏ qua', async () => {
  localStorage.setItem(KEY, '{"userId":"u-1","items":[{"windowTitle":"x"}]}')
  const { outbox, raise } = setup()
  outbox.open('u-1')
  await settle()
  expect(raise).not.toHaveBeenCalled()
  expect(localStorage.getItem(KEY)).toBeNull()
})
