import type { Role, SessionUser } from '@/types'
import { api } from './client'

// Endpoint auth-service renderer gọi (OpenAPI auth-service). Đăng nhập, đăng ký (bước cuối), làm mới, đăng xuất
// đi qua main vì có refresh token (C08). Gửi và kiểm OTP không cần token, renderer gọi thẳng (desktop.md).

/** UserProfile trong OpenAPI auth-service. */
export interface UserProfileDto {
  userId: string
  email: string
  fullName: string
  displayName: string
  avatarUrl?: string | null
  roles: string[]
  createdAt?: string
  version: number
}

/** OtpSentResponse. */
export interface OtpSentDto {
  expiresInSeconds: number
  resendAfterSeconds: number
}

/** ResetTokenResponse. */
export interface ResetTokenDto {
  resetToken: string
  expiresInSeconds: number
}

/** VerificationTokenResponse. */
export interface VerificationTokenDto {
  verificationToken: string
  expiresInSeconds: number
}

export const authApi = {
  me: () => api<UserProfileDto>('/me'),
  /** UC-AUTH-01 bước 2. Lỗi: EMAIL_ALREADY_REGISTERED, OTP_RATE_LIMITED, EMAIL_DELIVERY_FAILED. */
  requestRegisterOtp: (email: string) =>
    api<OtpSentDto>('/auth/register/otp', { method: 'POST', body: { email }, auth: false }),
  /** UC-AUTH-01 bước 5. Lỗi: OTP_INVALID (kèm remainingAttempts), OTP_EXPIRED, OTP_ATTEMPTS_EXCEEDED. */
  verifyRegisterOtp: (email: string, otp: string) =>
    api<VerificationTokenDto>('/auth/register/verify', { method: 'POST', body: { email, otp }, auth: false }),
  /** UC-AUTH-04 bước 2. Luôn 202 dù email có tài khoản hay không (BR-AUTH-05). Lỗi: OTP_RATE_LIMITED. */
  requestPasswordResetOtp: (email: string) =>
    api<OtpSentDto>('/auth/password/forgot', { method: 'POST', body: { email }, auth: false }),
  /** UC-AUTH-04 bước 4. Lỗi như verifyRegisterOtp. */
  verifyPasswordResetOtp: (email: string, otp: string) =>
    api<ResetTokenDto>('/auth/password/verify', { method: 'POST', body: { email, otp }, auth: false }),
  /** UC-AUTH-04 bước 6. Lỗi: WEAK_PASSWORD, VERIFICATION_EXPIRED, IDENTITY_PROVIDER_UNAVAILABLE. */
  resetPassword: (resetToken: string, newPassword: string) =>
    api<void>('/auth/password/reset', { method: 'POST', body: { resetToken, newPassword }, auth: false }),
}

const ROLES: readonly string[] = ['USER', 'ADMIN'] satisfies Role[]

function isRole(value: string): value is Role {
  return ROLES.includes(value)
}

/** Hồ sơ từ `GET /me` thành người dùng của phiên. Vai trò lạ bị bỏ qua. */
export function toSessionUser(profile: UserProfileDto): SessionUser {
  return {
    userId: profile.userId,
    email: profile.email,
    displayName: profile.displayName,
    avatarUrl: profile.avatarUrl ?? null,
    roles: profile.roles.filter(isRole),
  }
}
