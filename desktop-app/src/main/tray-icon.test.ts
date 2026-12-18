import { describe, expect, it } from 'vitest'
import { drawOverlayDot, drawTrayIcon } from './tray-icon'

/** [r, g, b, a] của điểm ảnh (x, y) trong ảnh BGRA. */
function pixel(image: Buffer, size: number, x: number, y: number): number[] {
  const offset = (y * size + x) * 4
  return [image[offset + 2] ?? -1, image[offset + 1] ?? -1, image[offset] ?? -1, image[offset + 3] ?? -1]
}

describe('icon khay', () => {
  it('đủ điểm ảnh BGRA, góc trong suốt, nền màu chủ đạo, nét chữ trắng', () => {
    const image = drawTrayIcon(32, false)
    expect(image).toHaveLength(32 * 32 * 4)
    expect(pixel(image, 32, 0, 0)).toEqual([0, 0, 0, 0])
    expect(pixel(image, 32, 16, 26)).toEqual([37, 99, 235, 255])
    expect(pixel(image, 32, 9, 16)).toEqual([255, 255, 255, 255])
  })

  it('có thông báo chưa đọc thì thêm chấm đỏ ở góc trên bên phải', () => {
    expect(pixel(drawTrayIcon(32, false), 32, 25, 7)[0]).not.toBe(220)
    expect(pixel(drawTrayIcon(32, true), 32, 25, 7)).toEqual([220, 38, 38, 255])
  })

  it('chấm trên taskbar màu đỏ, viền trắng, ngoài viền trong suốt', () => {
    const dot = drawOverlayDot(16)
    expect(pixel(dot, 16, 8, 8)).toEqual([220, 38, 38, 255])
    expect(pixel(dot, 16, 0, 0)[3]).toBe(0)
  })
})
