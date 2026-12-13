-- Chép từ docs/database/team/init.sql. Sửa schema sau này: thêm V2__..., không sửa file này khi đã chạy.
-- meetmate_team: schema tham chiếu của team-service (V1__init.sql).

CREATE TABLE teams (
  id CHAR(36) PRIMARY KEY,
  name VARCHAR(100) NOT NULL,
  description VARCHAR(500) NULL,
  timezone VARCHAR(64) NOT NULL DEFAULT 'Asia/Ho_Chi_Minh',  -- tên IANA
  owner_id CHAR(36) NOT NULL,                 -- bản sao người có role OWNER trong team_members, đổi cùng transaction
  created_by CHAR(36) NOT NULL,
  idempotency_key VARCHAR(100) NULL,
  request_hash CHAR(64) NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  version BIGINT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_teams_idempotency (created_by, idempotency_key),
  CHECK (CHAR_LENGTH(name) BETWEEN 3 AND 100),
  CHECK ((idempotency_key IS NULL) = (request_hash IS NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Thêm thành viên: khóa dòng teams (SELECT ... FOR UPDATE) rồi đếm, để hai người vào cùng lúc không vượt V04.
CREATE TABLE team_members (
  id CHAR(36) PRIMARY KEY,
  team_id CHAR(36) NOT NULL,
  user_id CHAR(36) NOT NULL,
  role VARCHAR(10) NOT NULL,                  -- OWNER, MEMBER
  joined_via VARCHAR(20) NOT NULL,            -- CREATOR, INVITATION, INVITE_CODE
  invitation_id CHAR(36) NULL,
  joined_at DATETIME(6) NOT NULL,
  -- Mỗi nhóm đúng một OWNER. Chuyển quyền: hạ OWNER cũ trước, nâng người mới sau, cùng transaction.
  owner_slot CHAR(36) GENERATED ALWAYS AS (CASE WHEN role = 'OWNER' THEN team_id END) STORED,
  FOREIGN KEY (team_id) REFERENCES teams(id),
  UNIQUE KEY uk_team_members_member (team_id, user_id),
  UNIQUE KEY uk_team_members_owner (owner_slot),
  CHECK (role IN ('OWNER','MEMBER')),
  CHECK (joined_via IN ('CREATOR','INVITATION','INVITE_CODE')),
  INDEX idx_team_members_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE team_invitations (
  id CHAR(36) PRIMARY KEY,
  team_id CHAR(36) NOT NULL,
  email VARCHAR(254) NOT NULL,                -- chữ thường
  status VARCHAR(10) NOT NULL DEFAULT 'PENDING',
  invited_by CHAR(36) NOT NULL,
  expires_at DATETIME(6) NOT NULL,            -- tạo hoặc gửi lại cộng 7 ngày (V05)
  responded_at DATETIME(6) NULL,
  accepted_user_id CHAR(36) NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  version BIGINT NOT NULL DEFAULT 0,
  -- Mỗi email một lời mời đang chờ trong một nhóm.
  pending_slot VARCHAR(291) GENERATED ALWAYS AS (
    CASE WHEN status = 'PENDING' THEN CONCAT(team_id, ':', email) END) STORED,
  FOREIGN KEY (team_id) REFERENCES teams(id),
  UNIQUE KEY uk_team_invitations_pending (pending_slot),
  CHECK (email = LOWER(email) COLLATE utf8mb4_bin),
  CHECK (status IN ('PENDING','ACCEPTED','DECLINED','REVOKED','EXPIRED')),
  CHECK (status <> 'ACCEPTED' OR accepted_user_id IS NOT NULL),
  INDEX idx_team_invitations_team (team_id, status, created_at),
  INDEX idx_team_invitations_email (email, status),
  INDEX idx_team_invitations_expiry (status, expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE team_invite_codes (
  id CHAR(36) PRIMARY KEY,
  team_id CHAR(36) NOT NULL,
  code CHAR(8) NOT NULL,                      -- chữ hoa và số, bỏ ký tự dễ nhầm (0, O, 1, I)
  status VARCHAR(10) NOT NULL DEFAULT 'ACTIVE',  -- ACTIVE, REPLACED, DISABLED
  expires_at DATETIME(6) NOT NULL,            -- tạo cộng 7 ngày (V05)
  created_by CHAR(36) NOT NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  active_slot CHAR(36) GENERATED ALWAYS AS (CASE WHEN status = 'ACTIVE' THEN team_id END) STORED,
  FOREIGN KEY (team_id) REFERENCES teams(id),
  UNIQUE KEY uk_team_invite_codes_code (code),
  UNIQUE KEY uk_team_invite_codes_active (active_slot),
  CHECK (REGEXP_LIKE(code, '^[A-Z0-9]{8}$', 'c')),
  CHECK (status IN ('ACTIVE','REPLACED','DISABLED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Mỗi nhóm một dòng, tạo cùng lúc với nhóm (C04, C13).
CREATE TABLE team_settings (
  team_id CHAR(36) PRIMARY KEY,
  llm_mode VARCHAR(16) NOT NULL,              -- EXTERNAL_API, INTERNAL
  transcript_retention_days INT NOT NULL DEFAULT 90,
  minutes_retention_days INT NULL,            -- NULL: không tự xóa (mặc định)
  updated_by CHAR(36) NOT NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  version BIGINT NOT NULL DEFAULT 0,
  FOREIGN KEY (team_id) REFERENCES teams(id),
  CHECK (llm_mode IN ('EXTERNAL_API','INTERNAL')),
  CHECK (transcript_retention_days IN (30, 90, 180, 365)),
  CHECK (minutes_retention_days IS NULL OR minutes_retention_days IN (180, 365))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Chính sách giám sát mặc định của nhóm (UC-TEAM-06, C05). Chỉ áp dụng cho cuộc họp tạo sau lúc lưu.
CREATE TABLE team_focus_policies (
  team_id CHAR(36) PRIMARY KEY,
  focus_enabled_by_default BOOLEAN NOT NULL DEFAULT TRUE,
  camera_allowed BOOLEAN NOT NULL DEFAULT TRUE,  -- FALSE thì chủ trì không bật được camera
  default_level VARCHAR(10) NOT NULL DEFAULT 'MEDIUM',
  updated_by CHAR(36) NOT NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  version BIGINT NOT NULL DEFAULT 0,
  FOREIGN KEY (team_id) REFERENCES teams(id),
  CHECK (default_level IN ('LIGHT','MEDIUM','STRICT'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Ứng dụng nhóm coi là hợp lệ trong cuộc họp (BR-FOCUS-06). Khóa trỏ sang danh mục của focus-service, không FK.
CREATE TABLE team_app_exceptions (
  id CHAR(36) PRIMARY KEY,
  team_id CHAR(36) NOT NULL,
  catalog_item_key VARCHAR(50) NOT NULL,
  created_at DATETIME(6) NOT NULL,
  FOREIGN KEY (team_id) REFERENCES teams(id) ON DELETE CASCADE,
  UNIQUE KEY uk_team_app_exceptions_item (team_id, catalog_item_key)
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
