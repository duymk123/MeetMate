import { api, type ResponseInfo } from './client'
import type { ErrorMessages } from './errors'
import { focusKeys, type FocusLevel } from './focus'

// Endpoint cuộc họp của meeting-service (docs/api/meeting-service-openapi.yaml, UC-MEET-01 đến UC-MEET-09).

export type MeetingStatus = 'SCHEDULED' | 'LIVE' | 'PAUSED' | 'ENDED' | 'CANCELLED'
export type LiveCaptureMode = 'PER_DEVICE' | 'HOST_LOOPBACK' | 'ROOM'
export type CaptureMode = LiveCaptureMode | 'IMPORT'
/** `IN_APP`: gọi video trong MeetMate. `EXTERNAL`: link ngoài hoặc họp trực tiếp (C18). */
export type CallMode = 'EXTERNAL' | 'IN_APP'
export type ParticipantStatus = 'INVITED' | 'JOINED' | 'LEFT' | 'REMOVED'
export type ProcessingStatus =
  | 'NOT_STARTED' | 'PENDING' | 'TRANSCRIBING' | 'SUMMARIZING' | 'EXTRACTING' | 'COMPLETED' | 'FAILED'

export type PersonRef = { userId: string; displayName: string; avatarUrl?: string | null }
export type MeetingParticipant = PersonRef & {
  role: 'HOST' | 'PARTICIPANT'
  status: ParticipantStatus
  joinedAt?: string | null
  /** Máy người này gửi audio theo chế độ thu âm. */
  sendsAudio?: boolean
  /** Mic, camera của MeetMate đang bật trên máy người này. Họp `IN_APP` thì camera là camera của cuộc gọi. */
  micOn?: boolean
  cameraOn?: boolean
}
export type RoomMedia = { micOn: boolean; cameraOn: boolean }
export type FocusPolicy = { enabled: boolean; level: FocusLevel; cameraEnabled: boolean; appExceptions?: string[] }

export type MeetingSummary = {
  meetingId: string
  teamId: string
  teamName: string
  title: string
  status: MeetingStatus
  captureMode: CaptureMode
  scheduledStartAt?: string | null
  startedAt?: string | null
  endedAt?: string | null
  /** Múi giờ nhóm để hiển thị giờ hẹn. */
  timezone?: string
  host: PersonRef
  access: 'INVITED' | 'MINUTES_ONLY'
  consentRequired?: boolean
  processingStatus?: ProcessingStatus
  minutesStatus?: 'DRAFT' | 'PUBLISHED' | null
}

export type MeetingDetail = MeetingSummary & {
  description?: string | null
  expectedDurationMinutes?: number
  agenda?: { position: number; title: string }[]
  callMode?: CallMode
  externalMeetingUrl?: string | null
  termsVersion: number
  llmMode: 'EXTERNAL_API' | 'INTERNAL'
  focusPolicy: FocusPolicy
  /** Giờ hẹn trừ 30 phút (V06). */
  opensAt?: string
  /** Lúc bắt đầu cộng 4 giờ (V07). */
  autoEndAt?: string | null
  pauses?: { pausedAtMs: number; resumedAtMs?: number | null }[]
  endReason?: 'HOST_ENDED' | 'MAX_DURATION' | 'IMPORTED' | 'HOST_REMOVED' | null
  myRole: 'HOST' | 'PARTICIPANT'
  myStatus?: ParticipantStatus
  invitees?: MeetingParticipant[]
  version: number
}

export type PageMeta = { size: number; number: number; totalElements: number; totalPages: number }
export type MeetingPage = { content: MeetingSummary[]; page: PageMeta }

export type MeetingInput = {
  title: string
  description?: string
  scheduledStartAt?: string
  expectedDurationMinutes: number
  agenda: string[]
  inviteeIds: string[]
  captureMode: LiveCaptureMode
  callMode: CallMode
  focusPolicy: { enabled: boolean; level: FocusLevel; cameraEnabled: boolean }
  externalMeetingUrl?: string | null
}

export type Consent = { termsVersion: number; consentedAt: string }
export type MeetingTerms = {
  meetingId: string
  termsVersion: number
  sections: { key: string; title: string; body: string }[]
  myConsent?: Consent | null
}
/** Vé vào phòng gọi, hạn 10 phút (UC-MEET-05 A7). */
export type CallToken = { url: string; token: string; expiresAt: string }
export type JoinResult = { meeting: MeetingDetail; sendsAudio: boolean; heartbeatIntervalSeconds?: number }
export type MeetingBookmark = {
  bookmarkId: string
  createdBy: PersonRef
  offsetMs: number
  note?: string | null
  createdAt: string
}

export type MeetingFilter = {
  teamId?: string
  status?: MeetingStatus[]
  /** Lọc giờ hẹn, dùng cho dạng lịch. */
  from?: string
  to?: string
  q?: string
  page?: number
  size?: number
  sort?: string
}

const errorMessages: ErrorMessages = {
  NOT_FOUND: 'Không tìm thấy cuộc họp, hoặc bạn không được mời.',
  FORBIDDEN: 'Chỉ chủ trì được thực hiện thao tác này.',
  INVALID_STATE: 'Trạng thái cuộc họp vừa thay đổi. Hãy xem lại.',
  CONCURRENT_UPDATE: 'Cuộc họp vừa được sửa ở nơi khác. Hãy tải lại rồi sửa tiếp.',
  INVITEE_NOT_TEAM_MEMBER: 'Có người được mời không còn trong nhóm. Hãy chọn lại danh sách mời.',
  CAMERA_NOT_ALLOWED_BY_TEAM: 'Nhóm không cho phép giám sát bằng camera. Hãy tắt camera.',
  TEAM_SERVICE_UNAVAILABLE: 'Chưa kiểm được thành viên nhóm. Vui lòng thử lại sau.',
  AI_SERVICE_UNAVAILABLE: 'Chưa xác minh được thời gian lưu âm thanh. Vui lòng thử lại sau ít phút.',
  IDEMPOTENCY_KEY_REUSED: 'Yêu cầu trước đã được xử lý. Hãy kiểm tra danh sách cuộc họp.',
  TERMS_OUTDATED: 'Điều khoản vừa thay đổi. Hãy đọc và đồng ý lại.',
  CONSENT_REQUIRED: 'Bạn cần đồng ý điều khoản trước khi vào phòng.',
  HOST_NOT_JOINED: 'Bạn cần vào phòng trước khi bắt đầu.',
  MEETING_NOT_OPEN_YET: ({ body }) => typeof body?.opensAt === 'string'
    ? 'Phòng mở lúc ' + new Date(body.opensAt).toLocaleTimeString('vi-VN', { hour: '2-digit', minute: '2-digit' })
      + ' ngày ' + new Date(body.opensAt).toLocaleDateString('vi-VN') + '.'
    : 'Phòng chỉ mở từ 30 phút trước giờ hẹn.',
  BOOKMARK_LIMIT_REACHED: 'Cuộc họp đã đủ 100 mốc đánh dấu.',
}

const callErrorMessages: ErrorMessages = {
  ...errorMessages,
  INVALID_STATE: 'Chưa gọi được. Trạng thái cuộc họp vừa thay đổi, hãy xem lại.',
  CONSENT_REQUIRED: 'Bạn cần đồng ý điều khoản mới trước khi gọi.',
  CALL_SERVICE_UNAVAILABLE: 'Máy chủ chưa bật gọi video. Phòng họp và phiên âm vẫn chạy.',
}

export const meetingKeys = {
  all: ['meetings'] as const,
  list: (scope: string, filter: MeetingFilter) => ['meetings', 'list', scope, filter] as const,
  /** Cùng khóa với phần giám sát của phòng họp để hai bên dùng chung một bản. */
  detail: focusKeys.meeting,
  terms: (id: string) => ['meetings', 'terms', id] as const,
  bookmarks: (id: string) => ['meetings', 'bookmarks', id] as const,
}

const path = (id: string, action = '') => '/meetings/' + encodeURIComponent(id) + action
const post = <T>(url: string, body?: unknown, headers?: HeadersInit) =>
  api<T>(url, { method: 'POST', body, headers, errorMessages })

export const meetingsApi = {
  /** Mọi cuộc họp tôi được mời (SCR-08). */
  mine: (filter: MeetingFilter, signal?: AbortSignal) =>
    api<MeetingPage>('/meetings/me', { query: filter, signal, errorMessages }),
  /** Theo nhóm. Với ENDED có cả cuộc họp không được mời nhưng biên bản đã phát hành (access MINUTES_ONLY). */
  ofTeam: (teamId: string, filter: MeetingFilter, signal?: AbortSignal) =>
    api<MeetingPage>('/meetings', { query: { ...filter, teamId }, signal, errorMessages }),
  detail: (id: string, options: { signal?: AbortSignal; onResponse?: (info: ResponseInfo) => void } = {}) =>
    api<MeetingDetail>(path(id), { ...options, errorMessages }),
  create: (teamId: string, input: MeetingInput, key: string) =>
    post<MeetingDetail>('/meetings', { ...input, teamId }, { 'Idempotency-Key': key }),
  update: (id: string, input: MeetingInput, version: number) =>
    api<MeetingDetail>(path(id), { method: 'PATCH', body: { ...input, version }, errorMessages }),
  cancel: (id: string, reason?: string) => post<MeetingDetail>(path(id, '/cancel'), reason ? { reason } : {}),
  terms: (id: string, signal?: AbortSignal) => api<MeetingTerms>(path(id, '/terms'), { signal, errorMessages }),
  consent: (id: string, termsVersion: number) => post<Consent>(path(id, '/consent'), { termsVersion }),
  join: (id: string) => post<JoinResult>(path(id, '/join')),
  heartbeat: (id: string, media: RoomMedia) => post<void>(path(id, '/heartbeat'), media),
  leave: (id: string) => post<void>(path(id, '/leave')),
  callToken: (id: string) => api<CallToken>(path(id, '/call-token'), { method: 'POST', errorMessages: callErrorMessages }),
  change: (id: string, action: 'start' | 'pause' | 'resume' | 'end') => post<MeetingDetail>(path(id, '/' + action)),
  bookmarks: (id: string, signal?: AbortSignal) =>
    api<MeetingBookmark[]>(path(id, '/bookmarks'), { signal, errorMessages }),
  addBookmark: (id: string, note?: string) => post<MeetingBookmark>(path(id, '/bookmarks'), note ? { note } : {}),
  removeBookmark: (id: string, bookmarkId: string) =>
    api<void>(path(id, '/bookmarks/' + encodeURIComponent(bookmarkId)), { method: 'DELETE', errorMessages }),
}
