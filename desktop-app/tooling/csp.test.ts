import { describe, expect, it } from 'vitest'
import { buildCsp, resolveBackendOrigins } from './csp'

describe('resolveBackendOrigins', () => {
  it('thiếu biến thì dùng Gateway trên máy', () => {
    expect(resolveBackendOrigins({})).toEqual({
      apiOrigin: 'http://localhost:8080',
      wsOrigin: 'ws://localhost:8080',
      avatarOrigin: 'http://localhost:9000',
    })
  })

  it('chỉ lấy origin, bỏ đường dẫn và dấu / cuối', () => {
    expect(
      resolveBackendOrigins({
        VITE_API_BASE_URL: 'https://api.meetmate.vn/api/v1/',
        VITE_WS_BASE_URL: 'wss://api.meetmate.vn/ws/',
        VITE_MINIO_PUBLIC_URL: 'https://files.meetmate.vn/',
      }),
    ).toEqual({
      apiOrigin: 'https://api.meetmate.vn',
      wsOrigin: 'wss://api.meetmate.vn',
      avatarOrigin: 'https://files.meetmate.vn',
    })
  })

  it('từ chối URL sai scheme hoặc không parse được', () => {
    expect(() => resolveBackendOrigins({ VITE_API_BASE_URL: 'ws://localhost:8080' })).toThrow('VITE_API_BASE_URL')
    expect(() => resolveBackendOrigins({ VITE_WS_BASE_URL: 'http://localhost:8080' })).toThrow('VITE_WS_BASE_URL')
    expect(() => resolveBackendOrigins({ VITE_API_BASE_URL: 'localhost' })).toThrow('không phải URL hợp lệ')
    expect(() => resolveBackendOrigins({ VITE_MINIO_PUBLIC_URL: 'ws://localhost:9000' })).toThrow('VITE_MINIO_PUBLIC_URL')
  })
})

describe('buildCsp', () => {
  const origins = {
    apiOrigin: 'http://localhost:8080',
    wsOrigin: 'ws://localhost:8080',
    avatarOrigin: 'http://localhost:9000',
  }

  it('bản build giữ đúng chính sách của desktop.md', () => {
    expect(buildCsp(origins)).toBe(
      "default-src 'self'; " +
        "script-src 'self' 'wasm-unsafe-eval'; " +
        "worker-src 'self' blob:; " +
        "connect-src 'self' http://localhost:8080 ws://localhost:8080 https://*.livekit.cloud wss://*.livekit.cloud; " +
        "img-src 'self' data: blob: http://localhost:9000; " +
        "media-src 'self' blob: http://localhost:9000; " +
        "style-src 'self' 'unsafe-inline'; " +
        "object-src 'none'; base-uri 'none'; frame-ancestors 'none'",
    )
  })

  it('bản dev thêm script inline và kết nối tới dev server', () => {
    const csp = buildCsp({ ...origins, devServerOrigin: 'http://localhost:5173' })
    expect(csp).toContain("script-src 'self' 'wasm-unsafe-eval' 'unsafe-inline'")
    expect(csp).toContain('connect-src \'self\' http://localhost:8080 ws://localhost:8080 https://*.livekit.cloud wss://*.livekit.cloud http://localhost:5173 ws://localhost:5173')
  })

  it('bản build không có unsafe-inline cho script', () => {
    expect(buildCsp(origins)).not.toMatch(/script-src[^;]*unsafe-inline/)
  })
})
