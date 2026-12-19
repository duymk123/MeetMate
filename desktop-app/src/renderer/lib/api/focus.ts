import { api } from './client'
import { ApiError, type ErrorMessages } from './errors'

export type AppCategory = 'MEETING' | 'WORK' | 'SOCIAL' | 'VIDEO' | 'GAME' | 'OTHER'

/** CatalogItem của focus-service. processNames, windowTitleKeywords chỉ dùng để nhận diện trên máy. */
export type CatalogItem = {
  itemKey: string
  displayName: string
  category: AppCategory
  processNames: string[]
  windowTitleKeywords: string[]
  system?: boolean
  version?: number
}

export type AppCatalog = { catalogVersion: number; items: CatalogItem[] }

/** Mã tín hiệu (docs/architecture/focus-engine.md, mục "Tín hiệu"). */
export type SignalType = 'S1_OFF_MEETING_APP' | 'S2_ABSENT' | 'S3_NOT_LOOKING' | 'S4_IDLE_SILENT'
export type WarningStatus = 'RAISED' | 'ACKNOWLEDGED' | 'DISPUTED' | 'UPHELD' | 'DISMISSED'
export type DisputeDecision = 'UPHOLD' | 'DISMISS'

export type DisputeDto = {
  reason: string
  submittedAt: string
  /** null khi chủ trì chưa xử lý. */
  decision?: DisputeDecision | null
  response?: string | null
  resolvedAt?: string | null
}

export type WarningDto = {
  warningId: string
  sessionId: string
  meetingId: string
  userId: string
  signal: SignalType
  appCategory?: AppCategory | null
  catalogItemKey?: string | null
  catalogItemName?: string | null
  startedAt: string
  endedAt?: string | null
  durationSeconds?: number | null
  offsetMs?: number
  confidence: number
  status: WarningStatus
  dispute?: DisputeDto | null
}

export type ParticipantReportDto = {
  userId: string
  displayName: string
  monitoredSeconds: number
  selfPausedSeconds: number
  /** 0 đến 1. */
  focusRatio: number
  /** Chỉ có khóa của tín hiệu có cảnh báo; không tính cảnh báo DISMISSED. */
  warningCounts: Partial<Record<SignalType, number>>
  distractedSeconds: Partial<Record<SignalType, number>>
  unavailableSignals?: SignalType[]
  pendingDisputes?: number
}

export type ParticipantFocusDetail = {
  meetingId: string
  meetingTitle?: string
  userId: string
  /** null khi chưa có báo cáo, hoặc người này không có khoảng nào được giám sát. */
  report?: ParticipantReportDto | null
  /** null khi chưa có báo cáo. */
  disputeDeadline?: string | null
  warnings: WarningDto[]
}

/** Báo cáo cả cuộc họp, chỉ chủ trì (UC-FOCUS-05). */
export type MeetingFocusReport = {
  meetingId: string
  generatedAt: string
  disputeDeadline: string
  reviewDeadline: string
  participants: ParticipantReportDto[]
  /** Theo thời điểm bắt đầu, gồm cả cảnh báo DISMISSED. */
  timeline?: WarningDto[]
}

/** Số liệu không tên còn lại sau khi dữ liệu từng người bị xóa (BR-FOCUS-05). */
export type AnonymousSummary = {
  monitoredParticipants?: number
  averageFocusRatio?: number
  warningCounts?: Partial<Record<SignalType, number>>
}

export type MyFocusMeeting = {
  meetingId: string
  meetingTitle: string
  /** null khi cuộc họp đang diễn ra. */
  endedAt: string | null
  warningCount: number
  disputeDeadline?: string | null
}

export type MyFocusMeetingPage = {
  content: MyFocusMeeting[]
  page: { size: number; number: number; totalElements: number; totalPages: number }
}

const unavailable = 'Không tải được danh mục ứng dụng. Vui lòng thử lại.'
const catalogErrors: ErrorMessages = {
  NETWORK_ERROR: unavailable,
  SERVICE_UNAVAILABLE: unavailable,
  GATEWAY_TIMEOUT: unavailable,
  INTERNAL_ERROR: unavailable,
}

const focusErrors: ErrorMessages = {
  NOT_FOUND: 'Không tìm thấy dữ liệu giám sát này.',
  FOCUS_REPORT_EXPIRED: 'Dữ liệu giám sát của cuộc họp này đã hết hạn và đã bị xóa.',
  INVALID_STATE: 'Cảnh báo vừa đổi trạng thái. Vui lòng xem lại.',
  DISPUTE_WINDOW_CLOSED: 'Đã hết hạn giải trình.',
  DISPUTE_ALREADY_EXISTS: 'Bạn đã giải trình cảnh báo này rồi.',
  DISPUTE_REVIEW_CLOSED: 'Đã hết hạn xử lý giải trình.',
  FORBIDDEN: 'Chỉ chủ trì cuộc họp mới xử lý được giải trình.',
}

const reportErrors: ErrorMessages = {
  ...focusErrors,
  NOT_FOUND: 'Không tìm thấy báo cáo tập trung này.',
  FORBIDDEN: 'Chỉ chủ trì cuộc họp mới xem được báo cáo này.',
  REPORT_NOT_READY: 'Chưa có báo cáo. Báo cáo được tạo ngay sau khi cuộc họp kết thúc.',
  FOCUS_REPORT_EXPIRED: 'Đã hết hạn xử lý giải trình nên dữ liệu từng người đã bị xóa.',
}

/** Số liệu không tên đi kèm lỗi FOCUS_REPORT_EXPIRED của báo cáo cả cuộc họp; null với lỗi khác. */
export function anonymousSummaryOf(error: unknown): AnonymousSummary | null {
  const summary = error instanceof ApiError && error.code === 'FOCUS_REPORT_EXPIRED' ? error.body?.anonymousSummary : null
  return typeof summary === 'object' ? (summary as AnonymousSummary | null) : null
}

/** Đổi một cảnh báo của tôi xong thì invalidate `mine` để số liệu, hạn và trạng thái khớp với server. */
export const focusKeys = {
  mine: ['focus', 'me'] as const,
  myMeetings: (page: number) => ['focus', 'me', 'list', page] as const,
  myMeeting: (meetingId: string) => ['focus', 'me', 'detail', meetingId] as const,
  /** Xử lý một giải trình xong thì invalidate khóa này, gồm cả phần từng người. */
  report: (meetingId: string) => ['focus', 'report', meetingId] as const,
  participant: (meetingId: string, userId: string) => ['focus', 'report', meetingId, userId] as const,
}

const warningPath = (warningId: string, action: string) =>
  `/focus/warnings/${encodeURIComponent(warningId)}/${action}`

const reportPath = (meetingId: string) => `/focus/meetings/${encodeURIComponent(meetingId)}/report`

export const focusApi = {
  /** Danh mục ứng dụng mới nhất (UC-FOCUS-02, UC-TEAM-06). */
  appCatalog: () => api<AppCatalog>('/focus/app-catalog', { errorMessages: catalogErrors }),

  /** Cuộc họp tôi từng được giám sát còn dữ liệu, mới nhất trước (UC-FOCUS-06). `page` tính từ 0. */
  myMeetings: (page: number) =>
    api<MyFocusMeetingPage>('/focus/me/meetings', { query: { page, size: 20 }, errorMessages: focusErrors }),
  /** Dùng cả trong lúc họp (`report` là null) và sau họp. */
  myMeeting: (meetingId: string) =>
    api<ParticipantFocusDetail>('/focus/me/meetings/' + encodeURIComponent(meetingId), { errorMessages: focusErrors }),
  /** UC-FOCUS-05, chỉ chủ trì, sau khi cuộc họp kết thúc. */
  meetingReport: (meetingId: string) =>
    api<MeetingFocusReport>(reportPath(meetingId), { errorMessages: reportErrors }),
  participantReport: (meetingId: string, userId: string) =>
    api<ParticipantFocusDetail>(`${reportPath(meetingId)}/participants/${encodeURIComponent(userId)}`, {
      errorMessages: reportErrors,
    }),
  /** UC-FOCUS-06 A1. */
  acknowledge: (warningId: string) =>
    api<WarningDto>(warningPath(warningId, 'acknowledge'), { method: 'POST', errorMessages: focusErrors }),
  /** UC-FOCUS-07. */
  dispute: (warningId: string, reason: string) =>
    api<WarningDto>(warningPath(warningId, 'disputes'), { method: 'POST', body: { reason }, errorMessages: focusErrors }),
  /** UC-FOCUS-08, chỉ chủ trì. */
  resolveDispute: (warningId: string, body: { decision: DisputeDecision; response?: string }) =>
    api<WarningDto>(warningPath(warningId, 'dispute-resolution'), { method: 'POST', body, errorMessages: focusErrors }),
}
