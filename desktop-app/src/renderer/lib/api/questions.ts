import { api } from './client'
import { formatWait, type ErrorMessages } from './errors'

export type Answer = {
  answer: string
  found: boolean
  sources: { segmentId: string; startMs: number; speakerName?: string }[]
  aiGenerated: true
  remainingToday: number
}

const errorMessages: ErrorMessages = {
  NOT_FOUND: 'Bạn không có quyền xem hoặc chưa có phiên âm cho cuộc họp này.',
  INVALID_STATE: 'Chỉ có thể hỏi đáp sau khi cuộc họp kết thúc.',
  TRANSCRIPT_EXPIRED: 'Bản phiên âm đã hết hạn lưu.',
  LLM_MODE_UNAVAILABLE: 'Chế độ AI đã chọn cho cuộc họp không còn khả dụng.',
  LLM_UNAVAILABLE: 'AI đang gặp lỗi. Câu hỏi này không tính vào hạn mức. Hãy thử lại sau.',
  RATE_LIMITED: ({ retryAfterSeconds }) => 'Đã hết 20 lượt hỏi trong ngày. ' +
    (retryAfterSeconds ? 'Thử lại sau ' + formatWait(retryAfterSeconds) + '.' : 'Hãy thử lại vào ngày mai.'),
}

export function askQuestion(meetingId: string, question: string, signal: AbortSignal) {
  return api<Answer>('/transcripts/' + encodeURIComponent(meetingId) + '/questions', {
    method: 'POST', body: { question }, signal, errorMessages,
  })
}
