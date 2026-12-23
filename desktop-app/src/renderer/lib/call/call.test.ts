import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { ApiError } from '@/lib/api/errors'
import { callPerson, fakeCallServer } from '@/test/fake-call'
import { createCall } from './call'
import { CallRefusedError } from './transport'

const TICKET = { url: 'wss://x.livekit.cloud', token: 't', expiresAt: '2026-12-23T03:10:00Z' }

function setup() {
  const server = fakeCallServer()
  const ticket = vi.fn(async () => TICKET)
  const allowScreen = vi.fn(async () => undefined)
  const call = createCall({ ticket, open: server.open, allowScreen, micDevice: () => 'mic-2' })
  return { server, ticket, allowScreen, call, state: () => call.state.get() }
}
const settle = () => vi.advanceTimersByTimeAsync(0)

beforeEach(() => void vi.useFakeTimers())
afterEach(() => void vi.useRealTimers())

describe('vào, ra', () => {
  it('xin vé rồi nối; mic bật với mic đã chọn, camera tắt; vào lại cùng cuộc họp không nối thêm', async () => {
    const { server, ticket, call, state } = setup()
    call.join('m1')
    expect(state()).toMatchObject({ status: 'connecting', meetingId: 'm1' })
    await settle()
    expect(ticket).toHaveBeenCalledExactlyOnceWith('m1')
    expect(state()).toMatchObject({ status: 'connected', error: null, micOn: true, micSending: true, cameraOn: false, sharing: false })
    expect(server.connection!.setMic).toHaveBeenCalledExactlyOnceWith(true, 'mic-2')
    expect(server.connection!.setCamera).not.toHaveBeenCalled()
    call.join('m1')
    await settle()
    expect(server.tickets).toHaveLength(1)

    const { close } = server.connection!
    call.leave()
    expect(close).toHaveBeenCalledOnce()
    expect(state()).toMatchObject({ status: 'off', meetingId: null, people: [] })
    // Sự kiện tới muộn của phòng cũ không làm sống lại cuộc gọi.
    server.others = [callPerson('b')]
    server.show()
    server.events!.onEnd('lost')
    await vi.advanceTimersByTimeAsync(60_000)
    expect(state().people).toEqual([])
    expect(server.tickets).toHaveLength(1)
  })

  it('rời phòng lúc đang nối thì ngắt ngay khi nối xong', async () => {
    const { server, ticket, call, state } = setup()
    let give = (): void => undefined
    ticket.mockImplementationOnce(() => new Promise((resolve) => { give = () => resolve(TICKET) }))
    call.join('m1')
    call.leave()
    give()
    await settle()
    expect(server.tickets).toHaveLength(0)
    expect(state().status).toBe('off')
  })

  it('tắt mic trước khi nối xong thì không mở mic của cuộc gọi', async () => {
    const { server, call, state } = setup()
    call.join('m1')
    call.setMicOn(false)
    await settle()
    expect(state()).toMatchObject({ status: 'connected', micOn: false })
    expect(server.connection!.setMic).not.toHaveBeenCalled()
  })
})

describe('nối lại', () => {
  it('mất mạng thì chờ lâu dần, mỗi lần xin vé mới; nối được thì bật lại camera, không tự chia sẻ lại màn hình', async () => {
    const { server, ticket, call, state } = setup()
    call.join('m1')
    await settle()
    await call.setCamera(true)
    await call.shareScreen('11')
    expect(state()).toMatchObject({ cameraOn: true, sharing: true })

    ticket.mockRejectedValueOnce(new ApiError({ code: 'NETWORK_ERROR', status: 0 }))
    server.failures.push(new Error('ice'))
    server.events!.onEnd('lost')
    expect(state()).toMatchObject({ status: 'reconnecting', cameraOn: false, sharing: false, notice: 'Đã dừng chia sẻ màn hình vì mất kết nối.' })
    await settle()
    expect(state().error).toMatch(/đang tự thử lại/)
    await vi.advanceTimersByTimeAsync(2_000)
    expect(ticket).toHaveBeenCalledTimes(3)
    expect(state().status).toBe('reconnecting')
    await vi.advanceTimersByTimeAsync(3_999)
    expect(ticket).toHaveBeenCalledTimes(3)
    await vi.advanceTimersByTimeAsync(1)
    expect(ticket).toHaveBeenCalledTimes(4)
    expect(state()).toMatchObject({ status: 'connected', error: null, micSending: true, cameraOn: true, sharing: false })
  })

  it('LiveKit tự nối lại trong phiên thì chỉ đổi trạng thái', async () => {
    const { server, ticket, call, state } = setup()
    call.join('m1')
    await settle()
    server.events!.onInterrupted(true)
    expect(state().status).toBe('reconnecting')
    server.events!.onInterrupted(false)
    expect(state().status).toBe('connected')
    expect(ticket).toHaveBeenCalledOnce()
  })

  it.each([
    [new ApiError({ code: 'INVALID_STATE', status: 409 }), 'INVALID_STATE'],
    [new ApiError({ code: 'CONSENT_REQUIRED', status: 409 }), 'CONSENT_REQUIRED'],
    [new ApiError({ code: 'CALL_SERVICE_UNAVAILABLE', status: 503 }), 'CALL_SERVICE_UNAVAILABLE'],
    [new CallRefusedError(), null],
  ])('%s thì dừng, chờ người dùng thử lại', async (error, errorCode) => {
    const { ticket, call, state } = setup()
    ticket.mockRejectedValueOnce(error)
    call.join('m1')
    await vi.advanceTimersByTimeAsync(120_000)
    expect(ticket).toHaveBeenCalledOnce()
    expect(state()).toMatchObject({ status: 'failed', errorCode, error: expect.any(String) })
    call.retry()
    await settle()
    expect(state()).toMatchObject({ status: 'connected', error: null, errorCode: null })
  })

  it.each(['replaced', 'removed', 'closed'] as const)('%s thì không tự nối lại', async (reason) => {
    const { server, ticket, call, state } = setup()
    call.join('m1')
    await settle()
    call.setMicOn(false)
    server.events!.onEnd(reason)
    await vi.advanceTimersByTimeAsync(120_000)
    expect(ticket).toHaveBeenCalledOnce()
    expect(state()).toMatchObject({ status: 'failed', ended: reason, people: [], error: expect.any(String) })
    call.retry()
    await settle()
    // Đang tắt mic thì gọi lại vẫn tắt.
    expect(state()).toMatchObject({ status: 'connected', ended: null, micOn: false, micSending: false })
  })
})

describe('mic, camera, màn hình', () => {
  it('bấm mic liên tục thì làm lần lượt, lần cuối thắng', async () => {
    const { server, call, state } = setup()
    call.join('m1')
    await settle()
    let finish = (): void => undefined
    server.connection!.setMic.mockImplementationOnce(() => new Promise((resolve) => { finish = resolve }))
    call.setMicOn(false)
    call.setMicOn(true)
    call.setMicOn(false)
    finish()
    await settle()
    expect(server.connection!.setMic.mock.calls.map(([on]) => on)).toEqual([true, false, false])
    expect(state()).toMatchObject({ micOn: false, micSending: false })
  })

  it('mic bị chặn thì nút về tắt và nói lý do; lỗi khác thì tự thử lại', async () => {
    const { server, call, state } = setup()
    call.join('m1')
    await settle()
    call.setMicOn(false)
    await settle()
    server.connection!.setMic.mockRejectedValueOnce(new DOMException('', 'NotAllowedError'))
    call.setMicOn(true)
    await settle()
    expect(state()).toMatchObject({ micOn: false, notice: expect.stringContaining('chặn micro') })
    server.connection!.setMic.mockRejectedValueOnce(new Error('publish timeout'))
    call.setMicOn(true)
    await settle()
    expect(state()).toMatchObject({ micOn: true, micSending: false })
    await vi.advanceTimersByTimeAsync(3_000)
    expect(state()).toMatchObject({ micOn: true, micSending: true })
  })

  it('camera hỏng thì nói lý do, lần nối sau không tự bật', async () => {
    const { server, call, state } = setup()
    call.join('m1')
    await settle()
    server.connection!.setCamera.mockRejectedValueOnce(new DOMException('', 'NotFoundError'))
    await call.setCamera(true)
    expect(state()).toMatchObject({ cameraOn: false, busy: false, notice: 'Không tìm thấy camera trên máy này.' })
    server.events!.onEnd('lost')
    await settle()
    expect(state().status).toBe('connected')
    expect(server.connection!.setCamera).not.toHaveBeenCalled()
  })

  it('chia sẻ: mở lượt ở main trước, main từ chối thì báo; Windows ngừng chia sẻ thì nói', async () => {
    const { server, allowScreen, call, state } = setup()
    call.join('m1')
    await settle()
    await call.shareScreen('11')
    expect(allowScreen).toHaveBeenCalledExactlyOnceWith({ meetingId: 'm1', screenId: '11' })
    expect(allowScreen.mock.invocationCallOrder[0]!).toBeLessThan(server.connection!.setScreen.mock.invocationCallOrder[0]!)
    expect(state()).toMatchObject({ sharing: true, notice: null })
    server.self = { ...server.self, screen: null }
    server.show()
    expect(state()).toMatchObject({ sharing: false, notice: 'Đã dừng chia sẻ màn hình.' })

    await call.shareScreen('11')
    await call.stopShare()
    expect(state()).toMatchObject({ sharing: false, notice: null })
    allowScreen.mockRejectedValueOnce(new Error('no'))
    await call.shareScreen('11')
    expect(state()).toMatchObject({ sharing: false, busy: false, notice: 'Không chia sẻ được màn hình này. Hãy thử lại.' })
  })
})
