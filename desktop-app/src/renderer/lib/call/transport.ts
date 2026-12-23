// Phần cuộc gọi cần ở thư viện gọi video (mục "Gọi video" của desktop.md). call.ts chỉ biết các kiểu này; test dùng
// bản giả, app dùng livekit.ts.

export type CallTicket = { url: string; token: string; expiresAt: string }

/** Hình của một camera hoặc màn hình. Cùng một luồng thì cùng một đối tượng, nên dùng làm khóa của effect được. */
export interface CallPicture {
  /** Vẽ vào thẻ video, trả hàm gỡ. */
  attach(element: HTMLVideoElement): () => void
}

export type CallPerson = {
  /** LiveKit chỉ biết `userId`; tên, ảnh lấy từ danh sách người họp. */
  userId: string
  self: boolean
  speaking: boolean
  micOn: boolean
  camera: CallPicture | null
  screen: CallPicture | null
}

/**
 * Vì sao cuộc gọi dừng hẳn. `replaced`: cùng tài khoản vào gọi ở máy khác. `removed`: bị đưa ra. `closed`: phòng gọi bị
 * đóng. `lost`: mất kết nối, xin vé mới rồi nối lại được.
 */
export type CallEnd = 'replaced' | 'removed' | 'closed' | 'lost'

export interface CallEvents {
  onPeople(people: CallPerson[]): void
  /** LiveKit đang tự nối lại trong phiên này. */
  onInterrupted(interrupted: boolean): void
  onEnd(reason: CallEnd): void
}

export interface CallConnection {
  setMic(on: boolean, deviceId?: string): Promise<void>
  setCamera(on: boolean): Promise<void>
  /** Bật thì gọi `getDisplayMedia` ngay, nên phải mở lượt `capture:screen-allow` trước. */
  setScreen(on: boolean): Promise<void>
  /** Ngắt, tắt mọi mic, camera, màn hình của cuộc gọi. Sau đó không phát sự kiện nào nữa. */
  close(): void
}

/** LiveKit không nhận vé: thử lại ngay cũng vậy. */
export class CallRefusedError extends Error {
  constructor() {
    super('CALL_REFUSED')
    this.name = 'CallRefusedError'
  }
}

export type OpenCall = (ticket: CallTicket, events: CallEvents) => Promise<CallConnection>
