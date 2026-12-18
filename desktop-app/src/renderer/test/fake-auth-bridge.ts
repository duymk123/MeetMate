import type { AccessToken, MeetmateAuthApi, SessionEnded } from '@shared/ipc'
import { vi } from 'vitest'

/** `window.meetmate.auth` giả cho test renderer. Mặc định: chưa có phiên, đăng nhập được. */
export function installFakeAuthBridge() {
  const refreshedListeners = new Set<(token: AccessToken) => void>()
  const endedListeners = new Set<(event: SessionEnded) => void>()
  const bridge = {
    login: vi.fn<MeetmateAuthApi['login']>(async () => ({
      ok: true,
      value: { accessToken: 'access-1', expiresIn: 300, persisted: true },
    })),
    register: vi.fn<MeetmateAuthApi['register']>(async () => ({
      ok: true,
      value: { accessToken: 'access-1', expiresIn: 300, persisted: true },
    })),
    accessToken: vi.fn<MeetmateAuthApi['accessToken']>(async () => ({ ok: true, value: null })),
    logout: vi.fn<MeetmateAuthApi['logout']>(async () => undefined),
    onTokenRefreshed: (listener: (token: AccessToken) => void) => {
      refreshedListeners.add(listener)
      return () => {
        refreshedListeners.delete(listener)
      }
    },
    onSessionEnded: (listener: (event: SessionEnded) => void) => {
      endedListeners.add(listener)
      return () => {
        endedListeners.delete(listener)
      }
    },
  } satisfies MeetmateAuthApi
  Object.defineProperty(window, 'meetmate', { value: { auth: bridge }, configurable: true })
  return {
    bridge,
    emitTokenRefreshed: (token: AccessToken) => refreshedListeners.forEach((listener) => listener(token)),
    emitSessionEnded: (event: SessionEnded) => endedListeners.forEach((listener) => listener(event)),
  }
}

export function removeFakeAuthBridge(): void {
  Reflect.deleteProperty(window, 'meetmate')
}
