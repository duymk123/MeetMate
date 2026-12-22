import { api } from './client'
import type { ErrorMessages } from './errors'

export type TeamRole = 'OWNER' | 'DEPUTY' | 'SECRETARY' | 'MEMBER'

export type TeamSummary = {
  teamId: string
  name: string
  myRole: TeamRole
  memberCount: number
}

export type TeamDetail = TeamSummary & {
  description?: string | null
  timezone: string
  ownerId: string
  memberLimit: number
  createdAt: string
  version: number
}

export type CreateTeam = { name: string; description?: string; timezone: string }

/** UC-TEAM-05 E1: trưởng nhóm muốn rời thì chuyển quyền trước. */
export const OWNER_LEAVE_HINT = 'Bạn là trưởng nhóm. Hãy chuyển quyền trưởng nhóm cho một thành viên trước khi rời nhóm.'

// Câu báo lỗi riêng của team-service, đè lên bảng chung trong errors.ts.
const teamErrors: ErrorMessages = {
  TEAM_MEMBER_LIMIT_REACHED: 'Số thành viên và lời mời đang chờ đã đạt giới hạn nhóm.',
  INVALID_STATE: 'Trạng thái lời mời đã thay đổi. Vui lòng kiểm tra danh sách.',
  CONCURRENT_UPDATE: 'Nhóm vừa thay đổi. Vui lòng thử lại.',
  IDEMPOTENCY_KEY_REUSED: 'Khóa tạo nhóm đã được dùng cho nội dung khác.',
  CANNOT_REMOVE_SELF: 'Bạn cần chuyển quyền trưởng nhóm trước khi rời nhóm.',
  OWNER_CANNOT_LEAVE: OWNER_LEAVE_HINT,
  UNKNOWN_APP_CATEGORY: 'Có ứng dụng ngoại lệ không còn trong danh mục hệ thống. Hãy chọn lại rồi lưu.',
  FOCUS_SERVICE_UNAVAILABLE: 'Chưa kiểm được danh mục ứng dụng. Vui lòng thử lại sau.',
  LLM_MODE_UNAVAILABLE: 'Chế độ LLM này chưa được quản trị viên bật. Hãy chọn chế độ khác.',
  AI_SERVICE_UNAVAILABLE: 'Chưa kiểm được chế độ LLM. Vui lòng thử lại sau.',
  NOT_A_TEAM_MEMBER: 'Người được chọn không còn là thành viên của nhóm.',
  INVITATION_NOT_FOUND: 'Không tìm thấy lời mời hoặc mã mời.',
  INVITATION_EXPIRED: 'Lời mời hoặc mã mời đã hết hiệu lực.',
  ALREADY_TEAM_MEMBER: 'Bạn đã là thành viên của nhóm.',
  RATE_LIMITED: (error) => error.retryAfterSeconds !== undefined
    ? `Bạn đã thử quá nhiều mã. Thử lại sau ${error.retryAfterSeconds} giây.`
    : 'Bạn đã thử quá nhiều mã. Vui lòng thử lại sau.',
  VALIDATION_ERROR: 'Dữ liệu gửi lên không hợp lệ.',
  UNAUTHORIZED: 'Phiên đăng nhập đã hết hạn.',
  NETWORK_ERROR: 'Không thể kết nối dịch vụ nhóm.',
  SERVICE_UNAVAILABLE: 'Không thể kết nối dịch vụ nhóm.',
  TEAM_SERVICE_UNAVAILABLE: 'Không thể kết nối dịch vụ nhóm.',
  GATEWAY_TIMEOUT: 'Không thể kết nối dịch vụ nhóm.',
  INTERNAL_ERROR: 'Không thể kết nối dịch vụ nhóm.',
}

export function teamRequest<T>(path: string, options: RequestInit = {}): Promise<T> {
  return teamApiRequest<T>('/teams' + path, options)
}

/** Gọi team-service qua api client chung (token, 401, lỗi theo `code`). */
export function teamApiRequest<T>(path: string, options: RequestInit = {}): Promise<T> {
  return api<T>(path, {
    method: options.method,
    headers: options.headers,
    body: options.body ?? undefined,
    errorMessages: teamErrors,
  })
}

export const teamsApi = {
  list: () => teamRequest<TeamSummary[]>(''),
  detail: (id: string) => teamRequest<TeamDetail>('/' + encodeURIComponent(id)),
  create: (body: CreateTeam, key: string) => teamRequest<TeamDetail>('', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'Idempotency-Key': key },
    body: JSON.stringify(body),
  }),
}
