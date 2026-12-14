import { session } from '@/lib/auth/session'
import { isDevUser } from '@/lib/auth/dev-users'

export type TeamSummary = {
  teamId: string
  name: string
  myRole: 'OWNER' | 'MEMBER'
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

// NEN-DESK-02 cung cấp bridge này. Tài khoản dev dùng được với mock OpenAPI.
type AuthBridge = { auth?: { accessToken(): Promise<{ accessToken: string } | null> } }

export function teamRequest<T>(path: string, options: RequestInit = {}): Promise<T> {
  return teamApiRequest<T>('/teams' + path, options)
}

export async function teamApiRequest<T>(path: string, options: RequestInit = {}): Promise<T> {
  const auth = (window.meetmate as AuthBridge | undefined)?.auth
  const token = await auth?.accessToken()
  const user = session.get().user
  const headers = new Headers(options.headers)
  if (token) headers.set('Authorization', `Bearer ${token.accessToken}`)
  else if (!(import.meta.env.DEV && user && isDevUser(user))) {
    throw new Error('Vui lòng đăng nhập lại.')
  }
  const url = new URL('/api/v1' + path, import.meta.env.VITE_API_BASE_URL)
  const response = await fetch(url, { ...options, headers })
  if (!response.ok) {
    const problem = await response.json().catch(() => null)
    const codes: Record<string, string> = {
      TEAM_MEMBER_LIMIT_REACHED: 'Số thành viên và lời mời đang chờ đã đạt giới hạn nhóm.',
      INVALID_STATE: 'Trạng thái lời mời đã thay đổi. Vui lòng kiểm tra danh sách.',
      CONCURRENT_UPDATE: 'Nhóm vừa thay đổi. Vui lòng thử lại.',
      IDEMPOTENCY_KEY_REUSED: 'Khóa tạo nhóm đã được dùng cho nội dung khác.',
      FORBIDDEN: 'Bạn không có quyền thực hiện thao tác này.',
      CANNOT_REMOVE_SELF: 'Bạn cần chuyển quyền trưởng nhóm trước khi rời nhóm.',
      NOT_A_TEAM_MEMBER: 'Người được chọn không còn là thành viên của nhóm.',
      INVITATION_NOT_FOUND: 'Không tìm thấy lời mời hoặc mã mời.',
      INVITATION_EXPIRED: 'Lời mời hoặc mã mời đã hết hiệu lực.',
      ALREADY_TEAM_MEMBER: 'Bạn đã là thành viên của nhóm.',
      RATE_LIMITED: typeof problem?.retryAfterSeconds === 'number'
        ? `Bạn đã thử quá nhiều mã. Thử lại sau ${problem.retryAfterSeconds} giây.`
        : 'Bạn đã thử quá nhiều mã. Vui lòng thử lại sau.',
    }
    const messages: Record<number, string> = {
      400: 'Dữ liệu gửi lên không hợp lệ.',
      401: 'Phiên đăng nhập đã hết hạn.',
      404: 'Không tìm thấy dữ liệu được yêu cầu.',
    }
    throw Object.assign(new Error(codes[problem?.code] ?? messages[response.status] ?? 'Không thể kết nối dịch vụ nhóm.'), {
      status: response.status,
    })
  }
  return response.status === 204 ? undefined as T : response.json() as Promise<T>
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
