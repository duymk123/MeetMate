# meetmate_auth

Schema: [init.sql](init.sql). Use case: [01-auth.md](../../use-cases/01-auth.md), UC-ADM-01. API: [auth-service-openapi.yaml](../../api/auth-service-openapi.yaml).

```mermaid
erDiagram
    user_profiles {
        CHAR36 id PK "sub Keycloak"
        VARCHAR email UK
        VARCHAR display_name
        VARCHAR status
    }
    otp_challenges {
        CHAR36 id PK
        VARCHAR purpose
        VARCHAR email
        VARCHAR status
        CHAR64 token_hash UK
    }
    admin_audit_logs {
        CHAR36 id PK
        CHAR36 admin_id
        CHAR36 target_user_id
    }
    outbox_events {
        CHAR36 id PK
        VARCHAR event_type
    }
    user_profiles ||..o{ admin_audit_logs : "target_user_id, không FK"
```

`otp_challenges` không liên kết với `user_profiles`: OTP đăng ký có trước khi có tài khoản.

## Bảng

| Bảng | Nội dung | Ghi chú |
|---|---|---|
| `user_profiles` | Hồ sơ hiển thị của người dùng | `status` là bản sao trạng thái `enabled` của Keycloak. Khóa tài khoản: gọi Keycloak trước, thành công mới cập nhật bảng này trong cùng request |
| `otp_challenges` | Mỗi lần gửi OTP một dòng | Máy trạng thái bên dưới |
| `admin_audit_logs` | Nhật ký khóa, mở khóa tài khoản | Chỉ thêm |
| `outbox_events` | Phát `user.registered` | |

Máy trạng thái của `otp_challenges.status`:

| Từ | Sang | Khi |
|---|---|---|
| `PENDING` | `VERIFIED` | Nhập đúng OTP trước `expires_at`; sinh token, lưu `token_hash` |
| `PENDING` | `LOCKED` | Sai lần thứ 5 |
| `PENDING`, `VERIFIED` | `EXPIRED` | Quá `expires_at` hoặc `token_expires_at` (job dọn dẹp, hoặc lúc kiểm) |
| `PENDING`, `VERIFIED` | `SUPERSEDED` | Người dùng xin OTP mới cho cùng email và mục đích |
| `VERIFIED` | `CONSUMED` | Token được dùng ở `/auth/register` hoặc `/auth/password/reset` |

## Ràng buộc đáng chú ý

| Ràng buộc | Mục đích |
|---|---|
| `uk_user_profiles_email`, `CHECK (email = LOWER(email))` | Mỗi email một tài khoản, so sánh không phân biệt hoa thường (BR-AUTH-02) |
| `uk_otp_challenges_active` trên generated column `active_slot` | Mỗi email và mục đích chỉ có một challenge còn dùng được |
| `idx_otp_challenges_rate` | Đếm số lần gửi trong 1 giờ và kiểm 60 giây chờ gửi lại (V01) |

## Ánh xạ

| Nguồn | Bảng |
|---|---|
| `UserProfile`, `AdminUser`, `UserSummary` (OpenAPI) | `user_profiles` |
| `/auth/register/otp`, `/verify`, `/password/*` | `otp_challenges` |
| `/admin/users/{userId}/disable`, `/enable` | `user_profiles`, `admin_audit_logs` |
| `user.registered` (Kafka) | `outbox_events` |
