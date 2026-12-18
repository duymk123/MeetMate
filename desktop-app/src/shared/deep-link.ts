// Liên kết meetmate:// (mục "Liên kết meetmate://" của desktop.md). Main kiểm link Windows chuyển vào và link của
// thông báo; renderer dùng cùng hàm khi mở `Notification.link` (SCR-18). Chỉ nhận đường dẫn trong bảng của
// desktop.md, mỗi id phải là UUID. Không khớp thì trả null để bên gọi bỏ qua.

const PREFIX = 'meetmate://'
const MAX_LENGTH = 512
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i
const ID = ':id'

/** Bảng đường dẫn cho phép của desktop.md. Thêm loại thông báo mới thì thêm dòng ở desktop.md và ở đây. */
const PATTERNS: readonly (readonly string[])[] = [
  ['teams'],
  ['teams', ID],
  ['meetings', ID],
  ['meetings', ID, 'minutes'],
  ['meetings', ID, 'task-suggestions'],
  ['meetings', ID, 'focus-report'],
  ['tasks', ID],
  ['focus', 'me'],
  ['notifications'],
]

function matches(pattern: readonly string[], segments: readonly string[]): boolean {
  return (
    pattern.length === segments.length &&
    pattern.every((part, index) => {
      const segment = segments[index] ?? ''
      return part === ID ? UUID.test(segment) : part === segment
    })
  )
}

/** Đường dẫn trong app của một link, ví dụ `/meetings/<id>/minutes`; `null` khi link không hợp lệ. */
export function parseDeepLink(link: string): string | null {
  if (link.length > MAX_LENGTH || !link.toLowerCase().startsWith(PREFIX)) return null
  // Windows có thể thêm "/" ở cuối link.
  const rest = link.slice(PREFIX.length).replace(/\/$/, '')
  if (!/^[A-Za-z0-9-]+(\/[A-Za-z0-9-]+)*$/.test(rest)) return null
  const segments = rest.split('/')
  const pattern = PATTERNS.find((candidate) => matches(candidate, segments))
  if (!pattern) return null
  return '/' + segments.map((segment, index) => (pattern[index] === ID ? segment.toLowerCase() : segment)).join('/')
}
