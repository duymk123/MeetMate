import { vi } from 'vitest'
import type { CallConnection, CallEvents, CallPerson, CallPicture, CallTicket, OpenCall } from '@/lib/call/transport'

export const fakePicture = (): CallPicture => ({ attach: vi.fn(() => () => undefined) })

export const callPerson = (userId: string, changes: Partial<CallPerson> = {}): CallPerson =>
  ({ userId, self: false, speaking: false, micOn: true, camera: null, screen: null, ...changes })

/** LiveKit giả: người dùng `me` ở trong phòng gọi, bật tắt gì thì trạng thái đổi theo. */
export function fakeCallServer(me = 'me') {
  const server = {
    tickets: [] as CallTicket[],
    /** Mỗi phần tử là một lần nối sẽ lỗi. */
    failures: [] as Error[],
    events: null as CallEvents | null,
    others: [] as CallPerson[],
    self: callPerson(me, { self: true, micOn: false }),
    connection: null as null | { [K in keyof CallConnection]: ReturnType<typeof vi.fn<CallConnection[K]>> },
    show(): void {
      server.events?.onPeople([server.self, ...server.others])
    },
  }
  const change = (changes: Partial<CallPerson>): void => {
    server.self = { ...server.self, ...changes }
    server.show()
  }
  const open: OpenCall = async (ticket, events) => {
    server.tickets.push(ticket)
    const failure = server.failures.shift()
    if (failure) throw failure
    server.events = events
    server.self = callPerson(me, { self: true, micOn: false })
    server.connection = {
      setMic: vi.fn(async (on) => change({ micOn: on })),
      setCamera: vi.fn(async (on) => change({ camera: on ? fakePicture() : null })),
      setScreen: vi.fn(async (on) => change({ screen: on ? fakePicture() : null })),
      close: vi.fn(),
    }
    server.show()
    return server.connection
  }
  return Object.assign(server, { open })
}
