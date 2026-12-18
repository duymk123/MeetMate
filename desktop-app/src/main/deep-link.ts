import { parseDeepLink } from '../shared/deep-link'

// Nhận link meetmate:// từ Windows (mục "Liên kết meetmate://" của desktop.md). Lúc mở app link nằm trong
// process.argv; khi app đang chạy, instance mới chuyển argv cho instance này qua `second-instance` rồi thoát.

const SCHEME_PREFIX = 'meetmate:'

/**
 * Đường dẫn trong app của link trong argv. `undefined` khi argv không có link; `null` khi có link nhưng không
 * hợp lệ (bên gọi ghi cảnh báo, không ghi link vì có thể chứa id cuộc họp).
 */
export function deepLinkFromArgv(argv: readonly string[]): string | null | undefined {
  const link = argv.find((arg) => arg.toLowerCase().startsWith(SCHEME_PREFIX))
  if (link === undefined) return undefined
  return parseDeepLink(link)
}
