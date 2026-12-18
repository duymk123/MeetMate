// Icon tạm của khay hệ thống và chấm đỏ trên nút taskbar, vẽ bằng code để repo chưa cần file ảnh.
// Icon chính thức thay ở NEN-DESK-05 (đóng gói). Ảnh trả về là điểm ảnh BGRA nhân sẵn alpha, đúng dạng
// nativeImage.createFromBitmap nhận trên Windows.

type Rgba = readonly [number, number, number, number]

const BRAND: Rgba = [37, 99, 235, 255]
const WHITE: Rgba = [255, 255, 255, 255]
const RED: Rgba = [220, 38, 38, 255]
const CLEAR: Rgba = [0, 0, 0, 0]
const SUBSAMPLES = 4

/** Chữ M trên nền tròn, tọa độ từ 0 đến 1. */
const LETTER_M: readonly (readonly [number, number])[] = [
  [0.3, 0.7],
  [0.3, 0.32],
  [0.5, 0.56],
  [0.7, 0.32],
  [0.7, 0.7],
]
const STROKE_HALF_WIDTH = 0.06

function distanceToSegment(x: number, y: number, a: readonly [number, number], b: readonly [number, number]): number {
  const [ax, ay] = a
  const dx = b[0] - ax
  const dy = b[1] - ay
  const t = Math.max(0, Math.min(1, ((x - ax) * dx + (y - ay) * dy) / (dx * dx + dy * dy)))
  return Math.hypot(x - (ax + t * dx), y - (ay + t * dy))
}

function onLetter(x: number, y: number): boolean {
  for (let i = 1; i < LETTER_M.length; i += 1) {
    const from = LETTER_M[i - 1]
    const to = LETTER_M[i]
    if (from && to && distanceToSegment(x, y, from, to) <= STROKE_HALF_WIDTH) return true
  }
  return false
}

function appIconColor(x: number, y: number, withDot: boolean): Rgba {
  if (withDot) {
    const fromDot = Math.hypot(x - 0.78, y - 0.22)
    if (fromDot <= 0.17) return RED
    if (fromDot <= 0.23) return WHITE
  }
  if (Math.hypot(x - 0.5, y - 0.5) > 0.48) return CLEAR
  return onLetter(x, y) ? WHITE : BRAND
}

function overlayColor(x: number, y: number): Rgba {
  const fromCenter = Math.hypot(x - 0.5, y - 0.5)
  if (fromCenter <= 0.36) return RED
  if (fromCenter <= 0.48) return WHITE
  return CLEAR
}

/** Lấy mẫu 4 x 4 trong mỗi điểm ảnh để mép không răng cưa. */
function render(size: number, color: (x: number, y: number) => Rgba): Buffer {
  const pixels = Buffer.alloc(size * size * 4)
  for (let py = 0; py < size; py += 1) {
    for (let px = 0; px < size; px += 1) {
      let r = 0
      let g = 0
      let b = 0
      let a = 0
      for (let sy = 0; sy < SUBSAMPLES; sy += 1) {
        for (let sx = 0; sx < SUBSAMPLES; sx += 1) {
          const [cr, cg, cb, ca] = color((px + (sx + 0.5) / SUBSAMPLES) / size, (py + (sy + 0.5) / SUBSAMPLES) / size)
          const alpha = ca / 255
          r += cr * alpha
          g += cg * alpha
          b += cb * alpha
          a += ca
        }
      }
      const n = SUBSAMPLES * SUBSAMPLES
      const offset = (py * size + px) * 4
      pixels[offset] = Math.round(b / n)
      pixels[offset + 1] = Math.round(g / n)
      pixels[offset + 2] = Math.round(r / n)
      pixels[offset + 3] = Math.round(a / n)
    }
  }
  return pixels
}

/** Icon khay, có chấm đỏ khi còn thông báo chưa đọc. */
export function drawTrayIcon(size: number, withDot: boolean): Buffer {
  return render(size, (x, y) => appIconColor(x, y, withDot))
}

/** Chấm đỏ đặt lên nút MeetMate trên taskbar (`BrowserWindow.setOverlayIcon`). */
export function drawOverlayDot(size: number): Buffer {
  return render(size, overlayColor)
}
