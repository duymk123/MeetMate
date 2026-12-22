/// <reference types="vite/client" />

interface ImportMetaEnv {
  /** Gateway, ví dụ http://localhost:8080. electron.vite.config.ts luôn đặt giá trị. */
  readonly VITE_API_BASE_URL: string
  /** WebSocket qua Gateway, ví dụ ws://localhost:8080. */
  readonly VITE_WS_BASE_URL: string
  /** Phiên bản app cho header X-Client-Version. Không có khi chạy test. */
  readonly VITE_APP_VERSION?: string
}

interface ImportMeta {
  readonly env: ImportMetaEnv
}

interface Window {
  /** Hàm do preload công bố; không có khi chạy ngoài Electron (test). Renderer không có quyền Node.js (DA-1). */
  readonly meetmate: import('@shared/ipc').MeetmateApi | undefined
}
