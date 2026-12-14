// Kiểu giao diện. Kiểu DTO đúng như backend đặt ở types/api.ts khi có api client (NEN-DESK-02).

/** Vai trò nghiệp vụ, khớp `UserProfile.roles` trong OpenAPI auth-service. */
export type Role = 'USER' | 'ADMIN'

/** Người dùng của phiên hiện tại, lấy từ `GET /me` qua adapter. */
export interface SessionUser {
  userId: string
  email: string
  displayName: string
  avatarUrl: string | null
  roles: Role[]
}
