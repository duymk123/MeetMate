import type { LoopbackGate } from '../../capture/loopback-gate'
import type { ScreenGate } from '../../capture/screen-gate'

// C09, DA-5: trả nguồn cho `getDisplayMedia` của giao diện, chỉ có trên Windows. Hai việc dùng chung một handler vì
// session chỉ nhận một: thu âm hệ thống ở HOST_LOOPBACK (`audio: 'loopback'` của Electron, mục "Thu âm" của
// desktop.md) và chia sẻ màn hình trong cuộc gọi (mục "Gọi video"). Thêm macOS thì viết module tương ứng ở
// platform/darwin, không sửa phần còn lại.

/** Phần của yêu cầu `getDisplayMedia` cần dùng (DisplayMediaRequestHandlerHandlerRequest của Electron). */
export interface DisplayMediaRequest {
  securityOrigin: string
  audioRequested: boolean
}

export interface DisplayMediaStreams<Source> {
  video: Source
  audio?: 'loopback'
}

export interface DisplayMediaOptions<Source> {
  loopbackGate: LoopbackGate
  screenGate: ScreenGate
  /** `desktopCapturer.getSources({ types: ['screen'] })`: chỉ màn hình, không liệt kê cửa sổ. */
  getScreens(): Promise<readonly Source[]>
  isAppOrigin(origin: string): boolean
  warn(message: string): void
}

/**
 * Handler cho `session.setDisplayMediaRequestHandler`. Yêu cầu có xin audio cần lượt `capture:loopback-allow`: trả màn
 * hình đầu tiên kèm âm thanh hệ thống, vì Chromium bắt phải có video; renderer bỏ track video ngay. Yêu cầu không xin
 * audio cần lượt `capture:screen-allow`: trả đúng màn hình đã chọn, không có âm thanh. Còn lại thì từ chối (`null`).
 */
export function createDisplayMediaHandler<Source extends { display_id: string }>(
  options: DisplayMediaOptions<Source>,
): (request: DisplayMediaRequest, callback: (streams: DisplayMediaStreams<Source> | null) => void) => void {
  return (request, callback) => {
    // Lấy cả hai lượt: một yêu cầu sai cũng làm hết lượt đang mở.
    const loopback = options.loopbackGate.take()
    const screenId = options.screenGate.take()
    const allowed = request.audioRequested ? loopback : screenId !== null
    if (!allowed || !options.isAppOrigin(request.securityOrigin)) {
      callback(null)
      return
    }
    options
      .getScreens()
      .then((sources) => {
        // Máy một màn hình có lúc không ghi display_id.
        const screen = request.audioRequested || sources.length === 1
          ? sources[0]
          : sources.find((source) => source.display_id === screenId)
        if (!screen) {
          options.warn('Không có màn hình phù hợp để thu âm hệ thống hoặc chia sẻ')
          callback(null)
          return
        }
        callback(request.audioRequested ? { video: screen, audio: 'loopback' } : { video: screen })
      })
      .catch(() => {
        options.warn('Không lấy được danh sách màn hình')
        callback(null)
      })
  }
}
