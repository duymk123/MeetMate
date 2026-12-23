// Các quyết định bảo mật của main process, viết thành hàm thuần để test (mục "Cấu hình bảo mật Electron" của desktop.md).
// File này không import electron.

/** Nguồn giao diện: dev server Vite khi dev, file index.html trong gói khi build. */
export type RendererSource = { kind: 'dev-server'; origin: string } | { kind: 'file'; indexUrl: string }

export function devServerSource(url: string): RendererSource {
  return { kind: 'dev-server', origin: new URL(url).origin }
}

export function fileSource(indexFileUrl: string): RendererSource {
  return { kind: 'file', indexUrl: indexFileUrl }
}

function parse(url: string): URL | null {
  try {
    return new URL(url)
  } catch {
    return null
  }
}

// Windows không phân biệt hoa thường trong đường dẫn, và Chromium có thể mã hóa ký tự khác pathToFileURL.
function normalizeFilePath(url: URL): string | null {
  try {
    return `${url.host}${decodeURIComponent(url.pathname)}`.toLowerCase()
  } catch {
    return null
  }
}

/** Địa chỉ có thuộc nguồn giao diện không. Hash và query không tính, vì router dùng hash. */
export function isAppUrl(url: string, source: RendererSource): boolean {
  const target = parse(url)
  if (!target) return false
  if (source.kind === 'dev-server') return target.origin === source.origin
  const index = parse(source.indexUrl)
  if (target.protocol !== 'file:' || index === null) return false
  const targetPath = normalizeFilePath(target)
  return targetPath !== null && targetPath === normalizeFilePath(index)
}

/**
 * Origin có thuộc nguồn giao diện không, cho `setPermissionCheckHandler` vốn chỉ nhận origin.
 * Bản build mọi trang file:// đều chung origin; điều hướng đã bị chặn nên chỉ index.html của app mở được.
 */
export function isAppOrigin(origin: string, source: RendererSource): boolean {
  const target = parse(origin)
  if (!target) return false
  if (source.kind === 'dev-server') return target.origin === source.origin
  return target.protocol === 'file:'
}

/** LiveKit Cloud của cuộc gọi trong MeetMate (C18): chỉ kết nối có mã hóa, cổng mặc định, đúng tên miền. */
function isCallHost(target: URL): boolean {
  return ['https:', 'wss:'].includes(target.protocol) && target.port === '' && target.hostname.endsWith('.livekit.cloud')
}

/**
 * Yêu cầu mạng được phép của session: file trong thư mục giao diện, dev server, Gateway, MinIO và LiveKit.
 * CSP của index.html không áp dụng trong Web Worker chạy từ file://, nên main phải chặn thay. Worker của giám sát
 * tập trung giữ hình camera, không được gọi ra ngoài (BR-FOCUS-01).
 */
export function isAllowedRequest(url: string, source: RendererSource, backendOrigins: readonly string[]): boolean {
  const target = parse(url)
  if (!target) return false
  // Dữ liệu trong bộ nhớ của trang và công cụ DevTools (bản cài tắt DevTools), không ra mạng.
  if (['blob:', 'data:', 'devtools:'].includes(target.protocol)) return true
  if (backendOrigins.includes(target.origin) || isCallHost(target)) return true
  if (source.kind === 'dev-server') {
    return target.origin === source.origin || target.origin === source.origin.replace(/^http/, 'ws')
  }
  if (target.protocol !== 'file:') return false
  const index = parse(source.indexUrl)
  const root = index && normalizeFilePath(index)?.replace(/[^/]*$/, '')
  const path = normalizeFilePath(target)
  // `%2e%2e%5c` đi qua bộ phân tích URL mà không được rút gọn, nên kiểm sau khi giải mã.
  return !!root && path !== null && path.startsWith(root) && !/(^|[\\/])\.\.([\\/]|$)/.test(path)
}

/** Link ra ngoài chỉ mở bằng trình duyệt hệ thống khi là https. */
export function isSafeExternalUrl(url: string): boolean {
  return parse(url)?.protocol === 'https:'
}

/**
 * Quyền cấp cho trang thuộc nguồn giao diện: `media` (mic, camera) và `clipboard-sanitized-write`
 * (`navigator.clipboard.writeText`, ví dụ chép mã mời nhóm). Không cho đọc clipboard; mọi quyền khác bị từ chối.
 * Riêng `display-capture` (`getDisplayMedia`) chỉ cấp trong lượt cho phép thu âm hệ thống ở HOST_LOOPBACK
 * (capture/loopback-gate.ts) hoặc chia sẻ màn hình trong cuộc gọi (capture/screen-gate.ts).
 */
const GRANTED_PERMISSIONS: ReadonlySet<string> = new Set(['media', 'clipboard-sanitized-write'])

function isGranted(permission: string, captureOpen: boolean): boolean {
  return permission === 'display-capture' ? captureOpen : GRANTED_PERMISSIONS.has(permission)
}

export function shouldGrantPermission(
  permission: string,
  requestingUrl: string,
  source: RendererSource,
  captureOpen = false,
): boolean {
  return isGranted(permission, captureOpen) && isAppUrl(requestingUrl, source)
}

/** Như shouldGrantPermission, cho các lần Chromium hỏi lại quyền đã cấp (chỉ có origin). */
export function shouldGrantPermissionCheck(
  permission: string,
  requestingOrigin: string,
  source: RendererSource,
  captureOpen = false,
): boolean {
  return isGranted(permission, captureOpen) && isAppOrigin(requestingOrigin, source)
}
