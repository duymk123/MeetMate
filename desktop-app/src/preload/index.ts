// Preload chạy trong sandbox, chỉ công bố `window.meetmate` qua contextBridge.
// Không lộ ipcRenderer hay module Node.js ra renderer (desktop.md, bảng "Process").

import { contextBridge, ipcRenderer, type IpcRendererEvent } from 'electron'
import {
  IPC,
  type AccessToken,
  type ForegroundSample,
  type IdleSample,
  type LinkOpen,
  type MeetmateApi,
  type SessionEnded,
} from '../shared/ipc'

/** Đăng ký nghe một sự kiện từ main, bỏ tham số event của Electron, trả hàm hủy. */
function listen<T>(channel: string, listener: (payload: T) => void): () => void {
  const handler = (_event: IpcRendererEvent, payload: T): void => listener(payload)
  ipcRenderer.on(channel, handler)
  return () => {
    ipcRenderer.removeListener(channel, handler)
  }
}

const api: MeetmateApi = {
  auth: {
    login: (params) => ipcRenderer.invoke(IPC.authLogin, params),
    register: (params) => ipcRenderer.invoke(IPC.authRegister, params),
    accessToken: () => ipcRenderer.invoke(IPC.authAccessToken),
    logout: () => ipcRenderer.invoke(IPC.authLogout),
    onTokenRefreshed: (listener) => listen<AccessToken>(IPC.authTokenRefreshed, listener),
    onSessionEnded: (listener) => listen<SessionEnded>(IPC.authSessionEnded, listener),
  },
  notify: {
    show: (params) => ipcRenderer.invoke(IPC.notifyShow, params),
  },
  tray: {
    setUnread: (params) => ipcRenderer.invoke(IPC.trayUnread, params),
  },
  link: {
    onOpen: (listener) => listen<LinkOpen>(IPC.linkOpen, listener),
  },
  file: {
    pickRecording: () => ipcRenderer.invoke(IPC.pickRecording),
    readPart: (params) => ipcRenderer.invoke(IPC.readPart, params),
    save: (params) => ipcRenderer.invoke(IPC.fileSave, params),
  },
  app: {
    setQuitGuard: (params) => ipcRenderer.invoke(IPC.quitGuard, params),
  },
  capture: {
    allowLoopback: (params) => ipcRenderer.invoke(IPC.captureLoopbackAllow, params),
    screens: () => ipcRenderer.invoke(IPC.captureScreens),
    allowScreen: (params) => ipcRenderer.invoke(IPC.captureScreenAllow, params),
  },
  focus: {
    start: (params) => ipcRenderer.invoke(IPC.focusStart, params),
    stop: () => ipcRenderer.invoke(IPC.focusStop),
    updateCatalog: (catalog) => ipcRenderer.invoke(IPC.catalogUpdate, catalog),
    onForeground: (listener) => listen<ForegroundSample>(IPC.focusForeground, listener),
    onIdle: (listener) => listen<IdleSample>(IPC.focusIdle, listener),
  },
}

contextBridge.exposeInMainWorld('meetmate', api)
