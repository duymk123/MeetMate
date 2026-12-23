import { describe, expect, it, vi } from 'vitest'
import { createLoopbackGate } from '../../capture/loopback-gate'
import { createScreenGate } from '../../capture/screen-gate'
import { createDisplayMediaHandler } from './display-media'

const APP = 'http://localhost:5173'
const LEFT = { display_id: '11' }
const RIGHT = { display_id: '22' }
const AUDIO = { securityOrigin: APP, audioRequested: true }
const SCREEN = { securityOrigin: APP, audioRequested: false }

function setup(sources: readonly { display_id: string }[] | Error = [LEFT, RIGHT]) {
  const loopbackGate = createLoopbackGate(() => 0, 10_000)
  const screenGate = createScreenGate(() => 0, 10_000)
  const warn = vi.fn()
  const handler = createDisplayMediaHandler({
    loopbackGate,
    screenGate,
    getScreens: () => (sources instanceof Error ? Promise.reject(sources) : Promise.resolve(sources)),
    isAppOrigin: (origin) => origin === APP,
    warn,
  })
  const run = (request = AUDIO) => new Promise<unknown>((resolve) => handler(request, resolve))
  return { loopbackGate, screenGate, warn, run }
}

describe('thu âm hệ thống', () => {
  it('có lượt cho phép thì trả màn hình đầu tiên kèm âm thanh hệ thống, một lần', async () => {
    const { loopbackGate, run } = setup()
    loopbackGate.allow()
    await expect(run()).resolves.toEqual({ video: LEFT, audio: 'loopback' })
    await expect(run()).resolves.toBeNull()
  })

  it('không có lượt, khác nguồn giao diện hoặc không xin audio thì từ chối', async () => {
    const { loopbackGate, run } = setup()
    await expect(run()).resolves.toBeNull()
    loopbackGate.allow()
    await expect(run({ securityOrigin: 'https://evil.example', audioRequested: true })).resolves.toBeNull()
    loopbackGate.allow()
    await expect(run(SCREEN)).resolves.toBeNull()
  })

  it('không lấy được màn hình thì từ chối và cảnh báo', async () => {
    for (const sources of [[], new Error('boom')]) {
      const { loopbackGate, warn, run } = setup(sources)
      loopbackGate.allow()
      await expect(run()).resolves.toBeNull()
      expect(warn).toHaveBeenCalledTimes(1)
    }
  })
})

describe('chia sẻ màn hình', () => {
  it('trả đúng màn hình đã chọn, không có âm thanh, một lần', async () => {
    const { screenGate, run } = setup()
    screenGate.allow('22')
    await expect(run(SCREEN)).resolves.toEqual({ video: RIGHT })
    await expect(run(SCREEN)).resolves.toBeNull()
  })

  it('lượt chia sẻ không cho lấy âm thanh hệ thống, và ngược nguồn thì từ chối', async () => {
    const { screenGate, run } = setup()
    screenGate.allow('22')
    await expect(run(AUDIO)).resolves.toBeNull()
    screenGate.allow('22')
    await expect(run({ securityOrigin: 'https://evil.example', audioRequested: false })).resolves.toBeNull()
  })

  it('màn hình vừa rút thì từ chối; máy một màn hình không cần khớp mã', async () => {
    const two = setup()
    two.screenGate.allow('33')
    await expect(two.run(SCREEN)).resolves.toBeNull()
    expect(two.warn).toHaveBeenCalledTimes(1)

    const one = setup([{ display_id: '' }])
    one.screenGate.allow('11')
    await expect(one.run(SCREEN)).resolves.toEqual({ video: { display_id: '' } })
  })
})
