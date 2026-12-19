import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { FakeAudioServer } from '@/test/fake-audio-server'
import type { AudioFrame } from './audio-frame'
import { createAudioStream, type AudioStreamEvent, type AudioStreamOptions } from './audio-stream'

const URL = 'ws://gateway.test/ws/audio?meetingId=0d6f2a1c-5b1e-4c2a-9f1e-2b7f6c0d9a11'
const CLIENT = '7c1d2e3f-4a5b-4c6d-8e9f-0a1b2c3d4e5f'

const frame = (seq: number): AudioFrame => ({ seq, capturedAtMs: seq * 200, pcm: Int16Array.from([seq, -seq]) })

function setup(overrides: Partial<AudioStreamOptions> = {}) {
  const server = new FakeAudioServer()
  const events: AudioStreamEvent[] = []
  const getToken = vi.fn(async () => 'access-1')
  const renewToken = vi.fn(async () => 'access-2')
  const warn = vi.fn()
  const stream = createAudioStream({
    url: URL,
    clientSessionId: CLIENT,
    getToken,
    renewToken,
    onEvent: (event) => events.push(event),
    webSocketFactory: server.factory,
    warn,
    ...overrides,
  })
  return { server, events, stream, getToken, renewToken, warn }
}

/** Chạy hết microtask (lấy token) và timer tới hạn. */
const flush = (ms = 0) => vi.advanceTimersByTimeAsync(ms)

beforeEach(() => {
  vi.useFakeTimers()
})

afterEach(() => {
  vi.useRealTimers()
})

describe('createAudioStream', () => {
  it('gửi auth ngay khi mở, chờ ready rồi gửi khung trong bộ đệm và khung mới', async () => {
    const { server, stream } = setup()
    stream.send(frame(0))
    stream.start()
    await flush()
    const socket = server.last
    expect(socket.url).toBe(URL)
    socket.open()
    expect(socket.texts).toEqual([{ type: 'auth', accessToken: 'access-1', clientSessionId: CLIENT, resumeFromSeq: 0 }])
    stream.send(frame(1))
    expect(socket.frames).toHaveLength(0)

    socket.ready()
    expect(stream.status.get()).toBe('streaming')
    stream.send(frame(2))
    expect(socket.frames.map((f) => f.seq)).toEqual([0, 1, 2])
    expect([...(socket.frames[2]?.pcm ?? [])]).toEqual([2, -2])
    expect(socket.frames[2]?.capturedAtMs).toBe(400)
  })

  it('mất mạng: nối lại sau 1 giây, resumeFromSeq là lastAckSeq + 1, chỉ gửi lại khung chưa ack', async () => {
    const { server, stream } = setup()
    stream.start()
    await flush()
    server.last.open()
    server.last.ready()
    for (let seq = 0; seq < 5; seq++) stream.send(frame(seq))
    server.last.ack(2)
    server.last.serverClose(1006)
    expect(stream.status.get()).toBe('reconnecting')
    stream.send(frame(5))

    await flush(999)
    expect(server.sockets).toHaveLength(1)
    await flush(1)
    const second = server.last
    second.open()
    expect(second.texts[0]).toMatchObject({ type: 'auth', resumeFromSeq: 3 })
    // Server đã lưu tới 3 dù chưa kịp gửi ack.
    second.ready(3)
    expect(second.frames.map((f) => f.seq)).toEqual([4, 5])
  })

  it('backoff 1, 2, 4 giây khi ai-service bận (4503), giữ bộ đệm, nối được thì đặt lại', async () => {
    const { server, stream } = setup()
    stream.send(frame(0))
    stream.start()
    await flush()
    server.last.serverClose(4503, 'AI_SERVICE_UNAVAILABLE')
    await flush(1_000)
    server.last.serverClose(4503)
    await flush(1_999)
    expect(server.sockets).toHaveLength(2)
    await flush(1)
    server.last.serverClose(1006)
    await flush(4_000)
    expect(server.sockets).toHaveLength(4)

    server.last.open()
    server.last.ready()
    expect(server.last.frames.map((f) => f.seq)).toEqual([0])
    server.last.serverClose(1006)
    await flush(1_000)
    expect(server.sockets).toHaveLength(5)
  })

  it('4401: lần mở sau hỏi main token mới', async () => {
    const { server, stream, renewToken } = setup()
    stream.start()
    await flush()
    server.last.open()
    server.last.serverClose(4401, 'UNAUTHORIZED')
    await flush(1_000)
    expect(renewToken).toHaveBeenCalledTimes(1)
    server.last.open()
    expect(server.last.texts[0]).toMatchObject({ accessToken: 'access-2' })
  })

  it.each([
    [4403, 'FORBIDDEN', ''],
    [4409, 'RELOAD_STATE', 'CONSENT_REQUIRED'],
    [4410, 'MEETING_ENDED', ''],
    [4429, 'DUPLICATE_STREAM', ''],
  ] as const)('mã đóng %i: dừng hẳn với lý do %s, không nối lại', async (code, reason, detail) => {
    const { server, stream, events } = setup()
    stream.start()
    await flush()
    server.last.open()
    server.last.ready()
    server.last.serverClose(code, detail)
    await flush(60_000)
    expect(server.sockets).toHaveLength(1)
    expect(stream.status.get()).toBe('stopped')
    expect(events).toEqual([detail ? { type: 'stopped', reason, detail } : { type: 'stopped', reason }])
    stream.send(frame(9))
  })

  it('frame ready khác 16 kHz, mono, 200 ms thì dừng PROTOCOL_MISMATCH', async () => {
    const { server, stream, events } = setup()
    stream.send(frame(0))
    stream.start()
    await flush()
    server.last.open()
    server.last.ready(-1, { sampleRate: 48000 })
    expect(events).toEqual([{ type: 'stopped', reason: 'PROTOCOL_MISMATCH' }])
    expect(server.last.closedWith).toBe(1000)
    expect(server.last.frames).toHaveLength(0)
  })

  it('không còn phiên thì dừng NO_SESSION, không mở socket', async () => {
    const { server, stream, events } = setup({ getToken: async () => null })
    stream.start()
    await flush()
    expect(server.sockets).toHaveLength(0)
    expect(events).toEqual([{ type: 'stopped', reason: 'NO_SESSION' }])
  })

  it('main chưa làm mới được token (mất mạng) thì thử lại theo backoff', async () => {
    const getToken = vi.fn().mockRejectedValueOnce(new Error('NETWORK_ERROR'))
    const { server, stream, renewToken } = setup({ getToken })
    stream.start()
    await flush()
    expect(server.sockets).toHaveLength(0)
    await flush(1_000)
    expect(renewToken).toHaveBeenCalledTimes(1)
    expect(server.sockets).toHaveLength(1)
  })

  it('bộ đệm đầy 60 giây (300 khung) thì bỏ khung cũ nhất và báo dropped', async () => {
    const { server, stream, events } = setup()
    stream.start()
    await flush()
    for (let seq = 0; seq < 302; seq++) stream.send(frame(seq))
    expect(events).toEqual([
      { type: 'dropped', frames: 1 },
      { type: 'dropped', frames: 1 },
    ])
    server.last.open()
    server.last.ready()
    expect(server.last.frames).toHaveLength(300)
    expect(server.last.frames[0]?.seq).toBe(2)
  })

  it('tạm dừng: bỏ khung chưa gửi thu từ mốc tạm dừng', async () => {
    const { server, stream } = setup()
    stream.start()
    await flush()
    for (let seq = 0; seq < 5; seq++) stream.send(frame(seq))
    stream.dropFrom(600)
    server.last.open()
    server.last.ready()
    expect(server.last.frames.map((f) => f.seq)).toEqual([0, 1, 2])
  })

  it('bản tạm và trạng thái phiên âm chậm chuyển lên màn hình; message lạ bị bỏ qua', async () => {
    const { server, stream, events, warn } = setup()
    stream.start()
    await flush()
    server.last.open()
    server.last.ready()
    server.last.reply({ type: 'partial', text: 'xin chào', startMs: 1200 })
    server.last.reply({ type: 'status', transcriptionLagging: true })
    server.last.reply({ type: 'something-new' })
    server.last.replyRaw('{không phải json')
    expect(events).toEqual([
      { type: 'partial', text: 'xin chào', startMs: 1200 },
      { type: 'lagging', lagging: true },
    ])
    expect(warn).toHaveBeenCalledTimes(1)
    expect(warn.mock.calls.flat().join(' ')).not.toContain('không phải json')
  })

  it('có token mới thì gửi frame token khi đã ready', async () => {
    const { server, stream } = setup()
    stream.updateToken('early')
    stream.start()
    await flush()
    server.last.open()
    stream.updateToken('too-early')
    server.last.ready()
    stream.updateToken('access-9')
    expect(server.last.texts.slice(1)).toEqual([{ type: 'token', accessToken: 'access-9' }])
  })

  it('không có ready sau 10 giây thì đóng và nối lại', async () => {
    const { server, stream, warn } = setup()
    stream.start()
    await flush()
    server.last.open()
    await flush(10_000)
    expect(server.sockets[0]?.closedWith).toBe(1000)
    expect(warn).toHaveBeenCalledTimes(1)
    await flush(1_000)
    expect(server.sockets).toHaveLength(2)
  })

  it('stop: đóng socket, không phát sự kiện, không nối lại', async () => {
    const { server, stream, events } = setup()
    stream.start()
    await flush()
    server.last.open()
    server.last.ready()
    stream.stop()
    expect(server.last.closedWith).toBe(1000)
    expect(stream.status.get()).toBe('stopped')
    await flush(60_000)
    expect(server.sockets).toHaveLength(1)
    expect(events).toEqual([])
  })
})
