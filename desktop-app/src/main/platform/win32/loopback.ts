import type { LoopbackGate } from '../../capture/loopback-gate'

// C09, DA-5: thu âm hệ thống chỉ có trên Windows (`audio: 'loopback'` của Electron). Main trả nguồn `screen` đầu
// tiên kèm âm thanh hệ thống vì Chromium bắt `getDisplayMedia` phải có video; renderer bỏ track video ngay
// (mục "Thu âm" của desktop.md). Thêm macOS thì viết module tương ứng ở platform/darwin, không sửa phần còn lại.

/** Phần của yêu cầu `getDisplayMedia` cần dùng (DisplayMediaRequestHandlerHandlerRequest của Electron). */
export interface DisplayMediaRequest {
  securityOrigin: string
  audioRequested: boolean
}

export interface LoopbackStreams<Source> {
  video: Source
  audio: 'loopback'
}

export interface LoopbackHandlerOptions<Source> {
  gate: LoopbackGate
  /** `desktopCapturer.getSources({ types: ['screen'] })`. */
  getScreens(): Promise<readonly Source[]>
  isAppOrigin(origin: string): boolean
  warn(message: string): void
}

/**
 * Handler cho `session.setDisplayMediaRequestHandler`. Chỉ trả âm thanh hệ thống khi renderer vừa xin lượt qua
 * `capture:loopback-allow`, yêu cầu đến từ giao diện của app và có xin audio. Còn lại thì từ chối (`null`).
 */
export function createLoopbackHandler<Source>(
  options: LoopbackHandlerOptions<Source>,
): (request: DisplayMediaRequest, callback: (streams: LoopbackStreams<Source> | null) => void) => void {
  return (request, callback) => {
    if (!options.gate.take() || !options.isAppOrigin(request.securityOrigin) || !request.audioRequested) {
      callback(null)
      return
    }
    options
      .getScreens()
      .then((sources) => {
        const screen = sources[0]
        if (!screen) {
          options.warn('Không có màn hình nào để thu âm hệ thống')
          callback(null)
          return
        }
        callback({ video: screen, audio: 'loopback' })
      })
      .catch(() => {
        options.warn('Không lấy được nguồn màn hình để thu âm hệ thống')
        callback(null)
      })
  }
}
