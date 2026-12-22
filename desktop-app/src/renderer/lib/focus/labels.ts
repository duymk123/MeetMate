import type { AppCategory, ParticipantReportDto, SignalType, WarningDto, WarningStatus } from '@/lib/api/focus'
import type { CameraProblem } from '@/lib/focus/camera'
import type { FocusMonitorStatus } from '@/lib/focus/monitor'
import { formatClockTime, formatDuration } from '@/lib/format'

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

/** Trạng thái giám sát của chính người dùng, hiện ở đầu trang và SCR-11 (FE-5). */
export const MONITOR_STATUS_LABELS: Record<Exclude<FocusMonitorStatus, 'off'>, string> = {
  waiting: 'Sẽ được giám sát khi cuộc họp bắt đầu',
  opening: 'Đang bật giám sát',
  active: 'Đang được giám sát',
  'self-paused': 'Bạn đã tạm dừng giám sát',
  'meeting-paused': 'Giám sát tạm dừng cùng cuộc họp',
  error: 'Chưa bật được giám sát',
}

/** Vì sao camera không chạy (UC-FOCUS-02 E1), hiện cho chính người dùng ở SCR-11. */
export const CAMERA_PROBLEM_LABELS: Record<CameraProblem, string> = {
  PERMISSION_DENIED:
    'Windows đang chặn camera. Mở Cài đặt, Quyền riêng tư và bảo mật, Camera rồi cho phép ứng dụng máy tính dùng camera.',
  NOT_FOUND: 'Không tìm thấy camera trên máy này.',
  IN_USE: 'Không mở được camera. Có thể ứng dụng khác đang dùng camera.',
  NO_FRAMES: 'Camera không gửi hình.',
  VISION_FAILED: 'Không chạy được phần nhận diện khuôn mặt.',
}

export const WARNING_STATUS_LABELS: Record<WarningStatus, string> = {
  RAISED: 'Chưa xác nhận',
  ACKNOWLEDGED: 'Đã xác nhận',
  DISPUTED: 'Chờ chủ trì xử lý',
  UPHELD: 'Chủ trì giữ cảnh báo',
  DISMISSED: 'Chủ trì đã bỏ cảnh báo',
}

/** Cuộc họp tắt camera, hoặc máy người này không đọc được camera. */
export function hasNoCameraData(report: ParticipantReportDto): boolean {
  return report.unavailableSignals?.some((signal) => signal === 'S2_ABSENT' || signal === 'S3_NOT_LOOKING') ?? false
}

/** Ứng dụng của cảnh báo S1. Server chỉ giữ mục danh mục, không có tên cửa sổ hay tên tiến trình (BR-FOCUS-01). */
export function warningApp({ catalogItemName, appCategory }: WarningDto): string | null {
  return catalogItemName ?? (appCategory ? APP_CATEGORY_LABELS[appCategory] : null)
}

/** "10:00:00 đến 10:04:20, kéo dài 4 phút 20 giây". */
export function warningPeriod({ startedAt, endedAt, durationSeconds }: WarningDto): string {
  if (!endedAt) return `Từ ${formatClockTime(startedAt)}, chưa kết thúc`
  const length = durationSeconds == null ? '' : `, kéo dài ${formatDuration(durationSeconds)}`
  return `${formatClockTime(startedAt)} đến ${formatClockTime(endedAt)}${length}`
}
