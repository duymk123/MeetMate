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

async function request<T>(path: string, options: RequestInit = {}): Promise<T> {
  const auth = (window.meetmate as AuthBridge | undefined)?.auth
  const token = await auth?.accessToken()
  const user = session.get().user
  const headers = new Headers(options.headers)
  if (token) headers.set('Authorization', `Bearer ${token.accessToken}`)
  else if (!(import.meta.env.DEV && user && isDevUser(user))) {
    throw new Error('Vui lòng đăng nhập lại.')
  }
  const url = new URL('/api/v1/teams' + path, import.meta.env.VITE_API_BASE_URL)
  const response = await fetch(url, { ...options, headers })
  if (!response.ok) {
    const messages: Record<number, string> = {
      400: 'Vui lòng kiểm tra tên nhóm, mô tả và múi giờ.',
      401: 'Phiên đăng nhập đã hết hạn.',
      404: 'Không tìm thấy nhóm.',
      409: 'Khóa tạo nhóm đã được dùng cho nội dung khác.',
    }
    throw Object.assign(new Error(messages[response.status] ?? 'Không thể kết nối dịch vụ nhóm.'), {
      status: response.status,
    })
  }
  return response.json() as Promise<T>
}

export const teamsApi = {
  list: () => request<TeamSummary[]>(''),
  detail: (id: string) => request<TeamDetail>('/' + encodeURIComponent(id)),
  create: (body: CreateTeam, key: string) => request<TeamDetail>('', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'Idempotency-Key': key },
    body: JSON.stringify(body),
  }),
}
