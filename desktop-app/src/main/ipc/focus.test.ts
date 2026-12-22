import { describe, expect, it, vi } from 'vitest'
import { IPC } from '../../shared/ipc'
import { registerFocusIpc } from './focus'

type FakeEvent = { trusted: boolean }
type Handler = (event: FakeEvent, ...args: unknown[]) => unknown

const PARAMS = { sessionId: '0d6f2a1c-5b1e-4c2a-9f1e-2b7f6c0d9a11', catalogVersion: 3, appExceptions: ['zalo'] }
const ITEM = { itemKey: 'youtube', category: 'VIDEO', processNames: [], windowTitleKeywords: ['YouTube'] }

function setup() {
  const handlers = new Map<string, Handler>()
  const target = {
    start: vi.fn(async () => true),
    stop: vi.fn(),
    updateCatalog: vi.fn(async () => undefined),
    warn: vi.fn(),
  }
  registerFocusIpc<FakeEvent>({ handle: (channel, listener) => handlers.set(channel, listener) }, target, (event) => event.trusted)
  const invoke = (channel: string, trusted: boolean, ...args: unknown[]) => {
    const handler = handlers.get(channel)
    if (!handler) throw new Error(`Chưa đăng ký ${channel}`)
    return Promise.resolve().then(() => handler({ trusted }, ...args))
  }
  return { target, invoke }
}

describe('registerFocusIpc', () => {
  it('từ chối lời gọi từ trang không phải giao diện của app', async () => {
    const { target, invoke } = setup()
    await expect(invoke(IPC.focusStart, false, PARAMS)).rejects.toThrow()
    await expect(invoke(IPC.focusStop, false)).rejects.toThrow()
    await expect(invoke(IPC.catalogUpdate, false, { catalogVersion: 3, items: [] })).rejects.toThrow()
    expect(target.start).not.toHaveBeenCalled()
    expect(target.stop).not.toHaveBeenCalled()
    expect(target.updateCatalog).not.toHaveBeenCalled()
  })

  it('focus:start trả started, focus:stop dừng', async () => {
    const { target, invoke } = setup()
    expect(await invoke(IPC.focusStart, true, PARAMS)).toEqual({ ok: true, value: { started: true } })
    expect(target.start).toHaveBeenCalledWith(PARAMS)
    target.start.mockResolvedValue(false)
    expect(await invoke(IPC.focusStart, true, PARAMS)).toEqual({ ok: true, value: { started: false } })
    await invoke(IPC.focusStop, true)
    expect(target.stop).toHaveBeenCalledTimes(1)
  })

  it('catalog:update chỉ giữ trường cần để phân loại', async () => {
    const { target, invoke } = setup()
    await invoke(IPC.catalogUpdate, true, {
      catalogVersion: 3,
      items: [{ ...ITEM, displayName: 'YouTube', system: false, version: 1 }],
    })
    expect(target.updateCatalog).toHaveBeenCalledWith({ catalogVersion: 3, items: [ITEM] })
  })

  it('tham số sai thì không làm gì, cảnh báo không kèm giá trị', async () => {
    const { target, invoke } = setup()
    expect(await invoke(IPC.focusStart, true, { ...PARAMS, sessionId: 'gia-tri-sai' })).toEqual({
      ok: false,
      error: { code: 'VALIDATION_ERROR', status: 400 },
    })
    await invoke(IPC.catalogUpdate, true, { catalogVersion: 3, items: [{ ...ITEM, category: 'gia-tri-sai' }] })
    expect(target.start).not.toHaveBeenCalled()
    expect(target.updateCatalog).not.toHaveBeenCalled()
    expect(target.warn).toHaveBeenCalledTimes(2)
    expect(JSON.stringify(target.warn.mock.calls)).not.toContain('gia-tri-sai')
  })
})
