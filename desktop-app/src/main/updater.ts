// Tự cập nhật bản cài (mục "Đóng gói và cập nhật" của desktop.md): kiểm lúc khởi động và mỗi 6 giờ, tải nền, chỉ hỏi
// cài khi không ở trong cuộc họp. Hàm ở đây không gọi Electron để test được.

const CHECK_EVERY_MS = 6 * 60 * 60 * 1000
const ASK_RETRY_MS = 60_000

export interface UpdaterDeps {
  /** Kiểm và tải nền bản mới. Lỗi mạng hoặc chưa có bản phát hành thì reject. */
  check(): Promise<unknown>
  onDownloaded(listener: (version: string) => void): void
  inMeeting(): boolean
  /** true khi người dùng chọn cài ngay. */
  ask(version: string): Promise<boolean>
  install(): void
  warn(message: string): void
}

/** Trả hàm dừng. Người dùng chọn "Để sau" thì không hỏi lại trong lần chạy này; bản mới được cài khi thoát app. */
export function startUpdater(deps: UpdaterDeps): () => void {
  let ready: string | null = null
  let asked = false

  const askWhenFree = async (): Promise<void> => {
    if (!ready || asked || deps.inMeeting()) return
    asked = true
    // Người dùng có thể vào phòng họp trong lúc hộp đang mở: để dành tới khi thoát app.
    if (await deps.ask(ready) && !deps.inMeeting()) deps.install()
  }
  const check = (): void => {
    deps.check().catch((error: unknown) => {
      deps.warn('Chưa kiểm được bản cập nhật: ' + (error instanceof Error ? error.message.split('\n')[0] : 'lỗi lạ'))
    })
  }

  deps.onDownloaded((version) => {
    ready = version
    void askWhenFree()
  })
  check()
  const checking = setInterval(check, CHECK_EVERY_MS)
  const asking = setInterval(() => void askWhenFree(), ASK_RETRY_MS)
  return () => {
    clearInterval(checking)
    clearInterval(asking)
  }
}
