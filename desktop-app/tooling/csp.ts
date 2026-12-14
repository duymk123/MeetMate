// Địa chỉ backend và Content Security Policy, tính lúc build (DA-6, mục "Cấu hình bảo mật Electron" của desktop.md).
// File này chạy trong electron.vite.config.ts, không nằm trong bản đóng gói.

export const DEFAULT_API_BASE_URL = 'http://localhost:8080'
export const DEFAULT_WS_BASE_URL = 'ws://localhost:8080'

export interface BackendOrigins {
  apiOrigin: string
  wsOrigin: string
}

function toOrigin(name: string, value: string, schemes: string[]): string {
  let url: URL
  try {
    url = new URL(value)
  } catch {
    throw new Error(`${name} không phải URL hợp lệ: "${value}"`)
  }
  if (!schemes.includes(url.protocol)) {
    throw new Error(`${name} phải dùng ${schemes.join(' hoặc ')}, đang là "${url.protocol}"`)
  }
  return url.origin
}

/** Đọc VITE_API_BASE_URL, VITE_WS_BASE_URL; thiếu thì dùng Gateway chạy trên máy. */
export function resolveBackendOrigins(env: Record<string, string | undefined>): BackendOrigins {
  return {
    apiOrigin: toOrigin('VITE_API_BASE_URL', env.VITE_API_BASE_URL || DEFAULT_API_BASE_URL, ['http:', 'https:']),
    wsOrigin: toOrigin('VITE_WS_BASE_URL', env.VITE_WS_BASE_URL || DEFAULT_WS_BASE_URL, ['ws:', 'wss:']),
  }
}

export interface CspOptions extends BackendOrigins {
  /** Dev server Vite, ví dụ http://localhost:5173. Chỉ truyền khi chạy `electron-vite dev`. */
  devServerOrigin?: string
}

/**
 * Chuỗi CSP đặt trong thẻ meta của index.html.
 *
 * Bản build giữ đúng chính sách trong desktop.md. Bản dev nới hai chỗ: `'unsafe-inline'` cho script vì
 * react-refresh chèn script inline, và kết nối tới dev server cho HMR.
 * `frame-ancestors` không có tác dụng khi khai qua thẻ meta; giữ lại để khớp tài liệu.
 */
export function buildCsp({ apiOrigin, wsOrigin, devServerOrigin }: CspOptions): string {
  const scriptSrc = ["'self'", "'wasm-unsafe-eval'"]
  const connectSrc = ["'self'", apiOrigin, wsOrigin]
  if (devServerOrigin) {
    const devWs = devServerOrigin.replace(/^http/, 'ws')
    scriptSrc.push("'unsafe-inline'")
    connectSrc.push(devServerOrigin, devWs)
  }
  return [
    "default-src 'self'",
    `script-src ${scriptSrc.join(' ')}`,
    "worker-src 'self' blob:",
    `connect-src ${connectSrc.join(' ')}`,
    "img-src 'self' data: blob:",
    "media-src 'self' blob:",
    "style-src 'self' 'unsafe-inline'",
    "object-src 'none'",
    "base-uri 'none'",
    "frame-ancestors 'none'",
  ].join('; ')
}
