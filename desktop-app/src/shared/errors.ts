// Mã lỗi khi response không có body ErrorResponse, suy theo HTTP status (mục 17.2 COMMON-ARCHITECTURE).
// Dùng chung cho main (gọi /auth/desktop/*) và api client của renderer.

export function codeFromStatus(status: number): string {
  if (status === 0) return 'NETWORK_ERROR'
  if (status === 400) return 'VALIDATION_ERROR'
  if (status === 401) return 'UNAUTHORIZED'
  if (status === 403) return 'FORBIDDEN'
  if (status === 404) return 'NOT_FOUND'
  if (status === 429) return 'RATE_LIMITED'
  if (status === 502 || status === 503) return 'SERVICE_UNAVAILABLE'
  if (status === 504) return 'GATEWAY_TIMEOUT'
  return 'INTERNAL_ERROR'
}
