/** Chữ cái đầu của tên gọi (từ cuối của tên hiển thị) cho ô ảnh đại diện. */
export function initials(displayName: string): string {
  const words = displayName.trim().split(/\s+/)
  return (words[words.length - 1]?.charAt(0) ?? '?').toUpperCase()
}
