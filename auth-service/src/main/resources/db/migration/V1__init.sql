-- Chép từ docs/database/auth/init.sql. Sửa schema sau này: thêm V2__..., không sửa file này khi đã chạy.
-- meetmate_auth: schema tham chiếu của auth-service (V1__init.sql).
-- Keycloak giữ mật khẩu, trạng thái enabled, phiên và brute force detection (V03).
-- auth-service giữ hồ sơ hiển thị, OTP, nhật ký quản trị.

CREATE TABLE user_profiles (
  id CHAR(36) PRIMARY KEY,                    -- = sub của Keycloak, cũng là userId ở mọi service
  email VARCHAR(254) NOT NULL,                -- chữ thường (BR-AUTH-02)
  full_name VARCHAR(100) NOT NULL,
  display_name VARCHAR(50) NOT NULL,          -- tên AI dùng để nhận người nói và người được giao việc
  avatar_object_key VARCHAR(255) NULL,        -- key trên MinIO bucket avatars; URL ký tạm khi trả API
  status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',  -- bản sao trạng thái enabled của Keycloak, để lọc danh sách admin
  disabled_at DATETIME(6) NULL,
  disabled_by CHAR(36) NULL,                  -- admin đã khóa
  disabled_reason VARCHAR(500) NULL,
  last_login_at DATETIME(6) NULL,             -- cập nhật khi /auth/desktop/login thành công
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  version BIGINT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_user_profiles_email (email),
  CHECK (email = LOWER(email) COLLATE utf8mb4_bin),
  CHECK (status IN ('ACTIVE','DISABLED')),
  CHECK (status = 'ACTIVE' OR (disabled_at IS NOT NULL AND disabled_reason IS NOT NULL)),
  INDEX idx_user_profiles_status (status, created_at),
  INDEX idx_user_profiles_name (full_name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Mỗi lần gửi OTP một dòng. Đếm dòng theo email trong 1 giờ để áp giới hạn 5 lần gửi (V01).
CREATE TABLE otp_challenges (
  id CHAR(36) PRIMARY KEY,
  purpose VARCHAR(20) NOT NULL,               -- REGISTER, PASSWORD_RESET
  email VARCHAR(254) NOT NULL,
  otp_hash CHAR(64) NOT NULL,                 -- SHA-256(otp + id), không lưu OTP gốc
  status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
  failed_attempts INT NOT NULL DEFAULT 0,     -- sai tối đa 5 lần thì LOCKED (V01)
  expires_at DATETIME(6) NOT NULL,            -- tạo cộng 5 phút
  verified_at DATETIME(6) NULL,
  token_hash CHAR(64) NULL,                   -- SHA-256 của verificationToken hoặc resetToken
  token_expires_at DATETIME(6) NULL,          -- verified_at cộng 15 phút
  consumed_at DATETIME(6) NULL,               -- token đã dùng để đăng ký hoặc đặt lại mật khẩu
  request_ip VARCHAR(45) NULL,
  created_at DATETIME(6) NOT NULL,
  -- Mỗi email và mục đích chỉ có một challenge còn dùng được; gửi OTP mới thì challenge cũ sang SUPERSEDED.
  active_slot VARCHAR(280) GENERATED ALWAYS AS (
    CASE WHEN status IN ('PENDING','VERIFIED') THEN CONCAT(purpose, ':', email) END) STORED,
  UNIQUE KEY uk_otp_challenges_active (active_slot),
  UNIQUE KEY uk_otp_challenges_token (token_hash),
  CHECK (purpose IN ('REGISTER','PASSWORD_RESET')),
  CHECK (status IN ('PENDING','VERIFIED','CONSUMED','EXPIRED','SUPERSEDED','LOCKED')),
  CHECK (failed_attempts BETWEEN 0 AND 5),
  CHECK (status <> 'VERIFIED' OR (token_hash IS NOT NULL AND token_expires_at IS NOT NULL)),
  INDEX idx_otp_challenges_rate (email, purpose, created_at),
  INDEX idx_otp_challenges_expiry (expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Nhật ký khóa, mở khóa tài khoản (UC-ADM-01, cùng cách ghi với BR-ADM-03). Chỉ thêm, không sửa.
CREATE TABLE admin_audit_logs (
  id CHAR(36) PRIMARY KEY,
  admin_id CHAR(36) NOT NULL,
  action VARCHAR(30) NOT NULL,                -- USER_DISABLED, USER_ENABLED
  target_user_id CHAR(36) NOT NULL,
  details JSON NULL,                          -- {"reason": "..."}
  created_at DATETIME(6) NOT NULL,
  CHECK (action IN ('USER_DISABLED','USER_ENABLED')),
  INDEX idx_admin_audit_logs_target (target_user_id, created_at),
  INDEX idx_admin_audit_logs_admin (admin_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE outbox_events (
  id CHAR(36) PRIMARY KEY,
  aggregate_id CHAR(36) NOT NULL,
  event_type VARCHAR(100) NOT NULL,
  payload JSON NOT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
  created_at DATETIME(6) NOT NULL,
  published_at DATETIME(6) NULL,
  CHECK (status IN ('PENDING','PUBLISHED')),
  INDEX idx_outbox_events_pending (status, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
