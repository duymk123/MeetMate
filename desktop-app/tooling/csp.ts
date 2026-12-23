// Địa chỉ backend và Content Security Policy, tính lúc build (DA-6, mục "Cấu hình bảo mật Electron" của desktop.md).
// File này chạy trong electron.vite.config.ts, không nằm trong bản đóng gói.

export const DEFAULT_API_BASE_URL = 'http://localhost:8080'
export const DEFAULT_WS_BASE_URL = 'ws://localhost:8080'
/** MinIO trên máy; auth-service ký URL ảnh đại diện cho địa chỉ này (MINIO_PUBLIC_ENDPOINT). */
export const DEFAULT_MINIO_PUBLIC_URL = 'http://localhost:9000'

/**
 * Cuộc gọi video trong MeetMate (C18): desktop nối thẳng tới LiveKit Cloud. Tên project nằm trong vé do meeting-service
 * cấp nên lúc build chỉ biết tên miền. Khớp `isCallHost` của src/main/security.ts.
 */
const CALL_SOURCES = ['https://*.livekit.cloud', 'wss://*.livekit.cloud']

export interface BackendOrigins {
  apiOrigin: string
  wsOrigin: string
  /** Nguồn MinIO duy nhất cho ảnh đại diện và audio ký tạm. */
  avatarOrigin: string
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

/** Đọc VITE_API_BASE_URL, VITE_WS_BASE_URL, VITE_MINIO_PUBLIC_URL; thiếu thì dùng địa chỉ trên máy. */
export function resolveBackendOrigins(env: Record<string, string | undefined>): BackendOrigins {
  return {
    apiOrigin: toOrigin('VITE_API_BASE_URL', env.VITE_API_BASE_URL || DEFAULT_API_BASE_URL, ['http:', 'https:']),
    wsOrigin: toOrigin('VITE_WS_BASE_URL', env.VITE_WS_BASE_URL || DEFAULT_WS_BASE_URL, ['ws:', 'wss:']),
    avatarOrigin: toOrigin('VITE_MINIO_PUBLIC_URL', env.VITE_MINIO_PUBLIC_URL || DEFAULT_MINIO_PUBLIC_URL, [
      'http:',
      'https:',
    ]),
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
export function buildCsp({ apiOrigin, wsOrigin, avatarOrigin, devServerOrigin }: CspOptions): string {
  const scriptSrc = ["'self'", "'wasm-unsafe-eval'"]
  const connectSrc = ["'self'", apiOrigin, wsOrigin, ...CALL_SOURCES]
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
    `img-src 'self' data: blob: ${avatarOrigin}`,
    `media-src 'self' blob: ${avatarOrigin}`,
    "style-src 'self' 'unsafe-inline'",
    "object-src 'none'",
    "base-uri 'none'",
    "frame-ancestors 'none'",
  ].join('; ')
}
