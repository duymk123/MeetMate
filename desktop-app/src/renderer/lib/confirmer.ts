type Options = { title: string; confirmLabel: string; destructive?: boolean }
export type Question = Options & { description: string; answer(agreed: boolean): void }

let show: ((question: Question) => void) | null = null

/**
 * Hỏi lại trước thao tác khó hoàn tác, thay cho window.confirm. Trả true khi người dùng bấm nút xác nhận. Màn hình cần
 * ô nhập hay trạng thái đang gửi trong hộp thì dùng thẳng ConfirmDialog.
 */
export const confirmer = {
  ask(description: string, options: Options): Promise<boolean> {
    return new Promise(resolve => {
      // Chưa có ConfirmHost thì coi như không đồng ý, để không làm thao tác khó hoàn tác khi chưa hỏi được.
      if (show) show({ ...options, description, answer: resolve })
      else resolve(false)
    })
  },
  attach(listener: (question: Question) => void): () => void {
    show = listener
    return () => { if (show === listener) show = null }
  },
}
