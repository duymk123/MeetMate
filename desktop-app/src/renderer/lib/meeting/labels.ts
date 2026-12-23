import type { CallMode, CaptureMode, LiveCaptureMode, MeetingStatus, ProcessingStatus } from '@/lib/api/meetings'
import type { FocusLevel } from '@/lib/api/focus'

export const MEETING_STATUS_LABELS: Record<MeetingStatus, string> = {
  SCHEDULED: 'Sắp tới',
  LIVE: 'Đang họp',
  PAUSED: 'Tạm dừng ghi',
  ENDED: 'Đã kết thúc',
  CANCELLED: 'Đã hủy',
}

export const CALL_LABELS: Record<CallMode, string> = {
  IN_APP: 'Trong MeetMate',
  EXTERNAL: 'Link ngoài hoặc họp trực tiếp',
}

/** Lời giải thích ở SCR-09 (C18). */
export const CALL_HINTS: Record<CallMode, string> = {
  IN_APP: 'Gọi video ngay trong app: nghe, thấy nhau và chia sẻ màn hình. Mỗi người cần mở MeetMate trên máy của mình.',
  EXTERNAL: 'Mọi người nói chuyện trên Meet, Zoom, Teams hoặc trong phòng. MeetMate chạy bên cạnh để ghi chép.',
}

export const CAPTURE_LABELS: Record<CaptureMode, string> = {
  PER_DEVICE: 'Mỗi người một mic',
  HOST_LOOPBACK: 'Thu qua máy chủ trì',
  ROOM: 'Một máy đặt trong phòng',
  IMPORT: 'Nhập từ file ghi âm',
}

/** Lời nhắc ở SCR-09 (UC-MEET-01 A2, A3) và phòng chờ. */
export const CAPTURE_HINTS: Record<LiveCaptureMode, string> = {
  PER_DEVICE: 'Máy của mỗi người thu giọng người đó, nên biết chính xác ai nói. Nên đeo tai nghe để mic không thu lại tiếng loa.',
  HOST_LOOPBACK: 'Máy chủ trì thu cả mic lẫn âm thanh hệ thống. Chủ trì cần để tiếng cuộc họp phát ra loa hoặc tai nghe của máy mình.',
  ROOM: 'Dành cho họp trực tiếp. Chỉ một máy trong phòng gửi âm thanh, máy khác chỉ xem phiên âm.',
}

export const FOCUS_LEVEL_LABELS: Record<FocusLevel, string> = { LIGHT: 'Nhẹ', MEDIUM: 'Vừa', STRICT: 'Chặt' }

export const PROCESSING_LABELS: Record<ProcessingStatus, string> = {
  NOT_STARTED: 'Chờ AI xử lý',
  PENDING: 'Chờ AI xử lý',
  TRANSCRIBING: 'Đang phiên âm',
  SUMMARIZING: 'Đang tóm tắt',
  EXTRACTING: 'Đang tìm công việc',
  COMPLETED: 'AI đã xử lý xong',
  FAILED: 'AI xử lý lỗi',
}

export const FAILURE_REASONS: Record<string, string> = {
  INSUFFICIENT_CONTENT: 'Phiên âm chưa đủ 50 từ để tự động tạo tóm tắt. Chủ trì có thể tự viết biên bản.',
  LLM_UNAVAILABLE: 'Dịch vụ tóm tắt chưa sẵn sàng. Hãy tạo lại sau ít phút.',
  LLM_MODE_UNAVAILABLE: 'Chế độ AI của cuộc họp chưa được quản trị viên cấu hình.',
  TRANSCRIPTION_FAILED: 'Không thể hoàn tất phiên âm.',
  EXTRACTION_FAILED: 'Đã tạo tóm tắt nhưng chưa trích xuất được công việc.',
}
