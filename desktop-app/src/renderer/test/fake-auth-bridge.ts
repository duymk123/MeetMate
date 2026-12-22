import type {
  AccessToken,
  ForegroundSample,
  IdleSample,
  LinkOpen,
  MeetmateAppApi,
  MeetmateAuthApi,
  MeetmateCaptureApi,
  MeetmateFileApi,
  MeetmateFocusApi,
  MeetmateNotifyApi,
  MeetmateTrayApi,
  SessionEnded,
} from '@shared/ipc'
import { vi } from 'vitest'

/**
 * `window.meetmate` giả cho test renderer: nhóm `auth` (mặc định chưa có phiên, đăng nhập được), `notify`, `tray`,
 * `capture` ghi lại lời gọi, `link` phát bằng `emitLinkOpen`, `focus` phát mẫu bằng `emitForeground`, `emitIdle`.
 */
export function installFakeAuthBridge() {
  const refreshedListeners = new Set<(token: AccessToken) => void>()
  const endedListeners = new Set<(event: SessionEnded) => void>()
  const linkListeners = new Set<(event: LinkOpen) => void>()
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
  const notify = { show: vi.fn<MeetmateNotifyApi['show']>(async () => undefined) }
  const tray = { setUnread: vi.fn<MeetmateTrayApi['setUnread']>(async () => undefined) }
  const capture = { allowLoopback: vi.fn<MeetmateCaptureApi['allowLoopback']>(async () => undefined) }
  const link = {
    onOpen: (listener: (event: LinkOpen) => void) => {
      linkListeners.add(listener)
      return () => {
        linkListeners.delete(listener)
      }
    },
  }
  const foregroundListeners = new Set<(sample: ForegroundSample) => void>()
  const idleListeners = new Set<(sample: IdleSample) => void>()
  const focus = {
    start: vi.fn<MeetmateFocusApi['start']>(async () => ({ ok: true, value: { started: true } })),
    stop: vi.fn<MeetmateFocusApi['stop']>(async () => undefined),
    updateCatalog: vi.fn<MeetmateFocusApi['updateCatalog']>(async () => undefined),
    onForeground: (listener: (sample: ForegroundSample) => void) => {
      foregroundListeners.add(listener)
      return () => {
        foregroundListeners.delete(listener)
      }
    },
    onIdle: (listener: (sample: IdleSample) => void) => {
      idleListeners.add(listener)
      return () => {
        idleListeners.delete(listener)
      }
    },
  } satisfies MeetmateFocusApi
  const file = {
    pickRecording: vi.fn<MeetmateFileApi['pickRecording']>(async () => ({ ok: true, value: null })),
    readPart: vi.fn<MeetmateFileApi['readPart']>(async () => ({ ok: true, value: new ArrayBuffer(0) })),
    save: vi.fn<MeetmateFileApi['save']>(async () => ({ ok: true, value: { saved: true } })),
  }
  const app = { setQuitGuard: vi.fn<MeetmateAppApi['setQuitGuard']>(async () => undefined) }
  Object.defineProperty(window, 'meetmate', {
    value: { auth: bridge, notify, tray, link, capture, focus, file, app },
    configurable: true,
  })
  return {
    bridge,
    file,
    app,
    notify,
    tray,
    capture,
    focus,
    emitForeground: (sample: ForegroundSample) => foregroundListeners.forEach((listener) => listener(sample)),
    emitIdle: (sample: IdleSample) => idleListeners.forEach((listener) => listener(sample)),
    emitTokenRefreshed: (token: AccessToken) => refreshedListeners.forEach((listener) => listener(token)),
    emitSessionEnded: (event: SessionEnded) => endedListeners.forEach((listener) => listener(event)),
    emitLinkOpen: (event: LinkOpen) => linkListeners.forEach((listener) => listener(event)),
  }
}

export function removeFakeAuthBridge(): void {
  Reflect.deleteProperty(window, 'meetmate')
}
