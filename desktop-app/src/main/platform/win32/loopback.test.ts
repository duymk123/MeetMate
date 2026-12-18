import { describe, expect, it, vi } from 'vitest'
import { createLoopbackGate } from '../../capture/loopback-gate'
import { createLoopbackHandler } from './loopback'

const APP = 'http://localhost:5173'

function setup(sources: readonly string[] | Error = ['screen:0', 'screen:1']) {
  const gate = createLoopbackGate(() => 0, 10_000)
  const warn = vi.fn()
  const handler = createLoopbackHandler<string>({
    gate,
    getScreens: () => (sources instanceof Error ? Promise.reject(sources) : Promise.resolve(sources)),
    isAppOrigin: (origin) => origin === APP,
    warn,
  })
  const run = (request = { securityOrigin: APP, audioRequested: true }) =>
    new Promise<unknown>((resolve) => handler(request, resolve))
  return { gate, warn, run }
}

describe('createLoopbackHandler', () => {
  it('có lượt cho phép thì trả màn hình đầu tiên kèm âm thanh hệ thống, một lần', async () => {
    const { gate, run } = setup()
    gate.allow()
    await expect(run()).resolves.toEqual({ video: 'screen:0', audio: 'loopback' })
    await expect(run()).resolves.toBeNull()
  })

  it('không có lượt cho phép thì từ chối', async () => {
    const { run } = setup()
    await expect(run()).resolves.toBeNull()
  })

  it('từ chối trang khác nguồn giao diện và yêu cầu không xin audio', async () => {
    const { gate, run } = setup()
    gate.allow()
    await expect(run({ securityOrigin: 'https://evil.example', audioRequested: true })).resolves.toBeNull()
    gate.allow()
    await expect(run({ securityOrigin: APP, audioRequested: false })).resolves.toBeNull()
  })

  it('không lấy được màn hình thì từ chối và cảnh báo', async () => {
    const empty = setup([])
    empty.gate.allow()
    await expect(empty.run()).resolves.toBeNull()
    expect(empty.warn).toHaveBeenCalledTimes(1)

    const failing = setup(new Error('boom'))
    failing.gate.allow()
    await expect(failing.run()).resolves.toBeNull()
    expect(failing.warn).toHaveBeenCalledTimes(1)
  })
})
