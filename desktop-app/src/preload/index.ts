// Preload chạy trong sandbox, chỉ công bố `window.meetmate` qua contextBridge.
// Không lộ ipcRenderer hay module Node.js ra renderer (desktop.md, bảng "Process").

import { contextBridge } from 'electron'
import type { MeetmateApi } from '../shared/ipc'

const api: MeetmateApi = {}

contextBridge.exposeInMainWorld('meetmate', api)
