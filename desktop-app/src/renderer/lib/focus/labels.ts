import type { AppCategory, SignalType, WarningStatus } from '@/lib/api/focus'

// Chữ hiển thị của giám sát tập trung, dùng chung cho SCR-07, SCR-11, SCR-16, SCR-17.

export const APP_CATEGORY_LABELS: Record<AppCategory, string> = {
  MEETING: 'Ứng dụng họp',
  WORK: 'Công việc',
  SOCIAL: 'Mạng xã hội, nhắn tin',
  VIDEO: 'Video',
  GAME: 'Trò chơi',
  OTHER: 'Khác',
}

export const SIGNAL_LABELS: Record<SignalType, string> = {
  S1_OFF_MEETING_APP: 'Dùng ứng dụng ngoài cuộc họp',
  S2_ABSENT: 'Rời khỏi máy',
  S3_NOT_LOOKING: 'Không nhìn màn hình',
  S4_IDLE_SILENT: 'Không tương tác',
}

export const WARNING_STATUS_LABELS: Record<WarningStatus, string> = {
  RAISED: 'Chưa xác nhận',
  ACKNOWLEDGED: 'Đã xác nhận',
  DISPUTED: 'Chờ chủ trì xử lý',
  UPHELD: 'Chủ trì giữ cảnh báo',
  DISMISSED: 'Chủ trì đã bỏ cảnh báo',
}
