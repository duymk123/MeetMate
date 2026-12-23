-- meetmate_meeting: schema tham chiếu của meeting-service (V1__init.sql).
-- Giá trị của nhóm được chụp vào meetings lúc tạo (BR-MEET-03) và không đổi theo cài đặt nhóm sau đó.

CREATE TABLE meetings (
  id CHAR(36) PRIMARY KEY,
  team_id CHAR(36) NOT NULL,
  team_name VARCHAR(100) NOT NULL,            -- chụp lúc tạo, dùng cho email và sự kiện
  timezone VARCHAR(64) NOT NULL,              -- múi giờ nhóm, chụp lúc tạo
  title VARCHAR(200) NOT NULL,
  description VARCHAR(2000) NULL,
  host_id CHAR(36) NOT NULL,                  -- người tạo, chủ trì (BR-MEET-01)
  status VARCHAR(10) NOT NULL DEFAULT 'SCHEDULED',
  capture_mode VARCHAR(16) NOT NULL DEFAULT 'PER_DEVICE',
  call_mode VARCHAR(10) NOT NULL DEFAULT 'EXTERNAL', -- IN_APP: gọi video trong MeetMate (C18, V5)
  scheduled_start_at DATETIME(6) NULL,        -- NULL với cuộc họp IMPORT
  expected_duration_minutes INT NOT NULL DEFAULT 60,
  external_meeting_url VARCHAR(500) NULL,
  terms_version INT NOT NULL DEFAULT 1,       -- tăng khi chính sách đổi (BR-MEET-05)
  -- Giá trị chụp từ nhóm (C04, C05, C13)
  llm_mode VARCHAR(16) NOT NULL,
  audio_retention_days INT NULL,
  CONSTRAINT chk_meetings_audio_days CHECK (audio_retention_days BETWEEN 0 AND 30),
  transcript_retention_days INT NOT NULL,
  minutes_retention_days INT NULL,
  focus_enabled BOOLEAN NOT NULL,
  focus_level VARCHAR(10) NOT NULL,
  camera_enabled BOOLEAN NOT NULL DEFAULT FALSE,
  focus_app_exceptions JSON NOT NULL,         -- ["figma", ...], chép từ team_app_exceptions
  -- Vòng đời
  started_at DATETIME(6) NULL,                -- mốc 0 của mọi *_ms; IMPORT: thời điểm cuộc họp thật diễn ra
  auto_end_at DATETIME(6) NULL,               -- started_at cộng 4 giờ (V07)
  ended_at DATETIME(6) NULL,
  end_reason VARCHAR(16) NULL,                -- HOST_ENDED, MAX_DURATION, IMPORTED, HOST_REMOVED (V2)
  cancelled_at DATETIME(6) NULL,
  cancelled_by CHAR(36) NULL,
  cancel_reason VARCHAR(500) NULL,
  -- Cuộc họp nhập (UC-MEET-10)
  recording_id CHAR(36) NULL,                 -- recordings.id của ai-service
  import_consent_confirmed_at DATETIME(6) NULL,
  -- Bản sao trạng thái job AI, cập nhật từ processing.progressed, summary.generated, processing.failed
  processing_status VARCHAR(16) NOT NULL DEFAULT 'NOT_STARTED',
  processing_failure_reason VARCHAR(30) NULL,
  processing_sequence INT NOT NULL DEFAULT 0, -- bỏ message có sequence nhỏ hơn
  processing_updated_at DATETIME(6) NULL,
  reprocess_count INT NOT NULL DEFAULT 0,     -- tối đa 5 (V11)
  idempotency_key VARCHAR(100) NULL,
  request_hash CHAR(64) NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  version BIGINT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_meetings_idempotency (host_id, idempotency_key),
  UNIQUE KEY uk_meetings_recording (recording_id),
  CHECK (status IN ('SCHEDULED','LIVE','PAUSED','ENDED','CANCELLED')),
  CHECK (capture_mode IN ('PER_DEVICE','HOST_LOOPBACK','ROOM','IMPORT')),
  CONSTRAINT chk_meetings_call_mode CHECK (call_mode IN ('EXTERNAL','IN_APP')),
  CONSTRAINT chk_meetings_call_capture CHECK (call_mode = 'EXTERNAL' OR capture_mode = 'PER_DEVICE'),
  CONSTRAINT chk_meetings_call_url CHECK (call_mode = 'EXTERNAL' OR external_meeting_url IS NULL),
  CHECK (llm_mode IN ('EXTERNAL_API','INTERNAL')),
  CHECK (focus_level IN ('LIGHT','MEDIUM','STRICT')),
  CHECK (end_reason IS NULL OR end_reason IN ('HOST_ENDED','MAX_DURATION','IMPORTED','HOST_REMOVED')),
  CHECK (processing_status IN ('NOT_STARTED','PENDING','TRANSCRIBING','SUMMARIZING','EXTRACTING','COMPLETED','FAILED')),
  CHECK (processing_failure_reason IS NULL OR processing_failure_reason IN
    ('INSUFFICIENT_CONTENT','LLM_UNAVAILABLE','LLM_MODE_UNAVAILABLE','TRANSCRIPTION_FAILED','EXTRACTION_FAILED')),
  CHECK (expected_duration_minutes BETWEEN 15 AND 240),
  CHECK (transcript_retention_days IN (30, 90, 180, 365)),
  CHECK (minutes_retention_days IS NULL OR minutes_retention_days IN (180, 365)),
  CHECK (reprocess_count BETWEEN 0 AND 5),
  CHECK (CHAR_LENGTH(title) BETWEEN 3 AND 200),
  CHECK (status NOT IN ('LIVE','PAUSED','ENDED') OR started_at IS NOT NULL),
  CHECK (status <> 'ENDED' OR (ended_at IS NOT NULL AND end_reason IS NOT NULL)),
  CHECK (status <> 'CANCELLED' OR cancelled_at IS NOT NULL),
  CHECK (ended_at IS NULL OR ended_at >= started_at),
  CHECK (capture_mode <> 'IMPORT' OR (recording_id IS NOT NULL AND import_consent_confirmed_at IS NOT NULL AND focus_enabled = FALSE)),
  CHECK (capture_mode = 'IMPORT' OR scheduled_start_at IS NOT NULL),
  CHECK (camera_enabled = FALSE OR focus_enabled = TRUE),
  INDEX idx_meetings_team (team_id, status, scheduled_start_at),
  INDEX idx_meetings_auto_end (status, auto_end_at),
  INDEX idx_meetings_schedule (status, scheduled_start_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE agenda_items (
  id CHAR(36) PRIMARY KEY,
  meeting_id CHAR(36) NOT NULL,
  position INT NOT NULL,                      -- 1 đến 20
  title VARCHAR(200) NOT NULL,
  FOREIGN KEY (meeting_id) REFERENCES meetings(id),
  UNIQUE KEY uk_agenda_items_position (meeting_id, position),
  CHECK (position BETWEEN 1 AND 20)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE meeting_participants (
  id CHAR(36) PRIMARY KEY,
  meeting_id CHAR(36) NOT NULL,
  user_id CHAR(36) NOT NULL,
  display_name VARCHAR(50) NOT NULL,          -- chụp lúc mời, cập nhật khi người đó vào phòng
  role VARCHAR(12) NOT NULL,                  -- HOST, PARTICIPANT
  status VARCHAR(10) NOT NULL DEFAULT 'INVITED',
  sends_audio BOOLEAN NOT NULL DEFAULT TRUE,  -- theo capture_mode: HOST_LOOPBACK, ROOM chỉ một máy gửi
  mic_on BOOLEAN NOT NULL DEFAULT FALSE,      -- mic, camera của MeetMate đang bật (UC-MEET-05 A6), vào phòng thì về FALSE
  camera_on BOOLEAN NOT NULL DEFAULT FALSE,
  first_joined_at DATETIME(6) NULL,
  last_joined_at DATETIME(6) NULL,
  last_heartbeat_at DATETIME(6) NULL,         -- quá 2 phút thì scheduler chuyển LEFT (UC-MEET-05 A4)
  left_at DATETIME(6) NULL,
  removed_at DATETIME(6) NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  version BIGINT NOT NULL DEFAULT 0,
  host_slot CHAR(36) GENERATED ALWAYS AS (CASE WHEN role = 'HOST' THEN meeting_id END) STORED,
  FOREIGN KEY (meeting_id) REFERENCES meetings(id),
  UNIQUE KEY uk_meeting_participants_user (meeting_id, user_id),
  UNIQUE KEY uk_meeting_participants_host (host_slot),
  CHECK (role IN ('HOST','PARTICIPANT')),
  CHECK (status IN ('INVITED','JOINED','LEFT','REMOVED')),
  CHECK (status <> 'REMOVED' OR removed_at IS NOT NULL),
  INDEX idx_meeting_participants_user (user_id, status),
  INDEX idx_meeting_participants_heartbeat (status, last_heartbeat_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Đồng ý điều khoản theo từng termsVersion. Không xóa khi chính sách đổi: đồng ý cũ tự mất hiệu lực vì khác terms_version.
CREATE TABLE meeting_consents (
  id CHAR(36) PRIMARY KEY,
  meeting_id CHAR(36) NOT NULL,
  user_id CHAR(36) NOT NULL,
  terms_version INT NOT NULL,
  terms_snapshot JSON NOT NULL,               -- các phần điều khoản người dùng đã đọc, để đối chiếu sau
  consented_at DATETIME(6) NOT NULL,
  FOREIGN KEY (meeting_id) REFERENCES meetings(id),
  UNIQUE KEY uk_meeting_consents_version (meeting_id, user_id, terms_version)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE meeting_pauses (
  id CHAR(36) PRIMARY KEY,
  meeting_id CHAR(36) NOT NULL,
  paused_at_ms BIGINT NOT NULL,
  resumed_at_ms BIGINT NULL,                  -- NULL khi đang tạm dừng, hoặc kết thúc lúc đang tạm dừng
  paused_by CHAR(36) NOT NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  open_slot CHAR(36) GENERATED ALWAYS AS (CASE WHEN resumed_at_ms IS NULL THEN meeting_id END) STORED,
  FOREIGN KEY (meeting_id) REFERENCES meetings(id),
  UNIQUE KEY uk_meeting_pauses_open (open_slot),
  CHECK (paused_at_ms >= 0),
  CHECK (resumed_at_ms IS NULL OR resumed_at_ms >= paused_at_ms),
  INDEX idx_meeting_pauses_meeting (meeting_id, paused_at_ms)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Tối đa 100 bookmark một cuộc họp: khóa dòng meetings rồi đếm.
CREATE TABLE meeting_bookmarks (
  id CHAR(36) PRIMARY KEY,
  meeting_id CHAR(36) NOT NULL,
  created_by CHAR(36) NOT NULL,
  offset_ms BIGINT NOT NULL,
  note VARCHAR(200) NULL,
  created_at DATETIME(6) NOT NULL,
  FOREIGN KEY (meeting_id) REFERENCES meetings(id),
  CHECK (offset_ms >= 0),
  INDEX idx_meeting_bookmarks_meeting (meeting_id, offset_ms)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE minutes (
  id CHAR(36) PRIMARY KEY,
  meeting_id CHAR(36) NOT NULL,
  status VARCHAR(10) NOT NULL DEFAULT 'DRAFT',
  latest_version_number INT NOT NULL DEFAULT 0,  -- 0 khi biên bản rỗng chưa có phiên bản (UC-SUM-01 A2)
  published_version_number INT NULL,          -- phiên bản thành viên không được mời đang thấy
  published_at DATETIME(6) NULL,
  published_by CHAR(36) NULL,
  expires_at DATETIME(6) NULL,                -- ended_at cộng minutes_retention_days; NULL là không xóa
  purged_at DATETIME(6) NULL,                 -- đã xóa phiên bản theo thời gian lưu (MINUTES_EXPIRED)
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  version BIGINT NOT NULL DEFAULT 0,
  FOREIGN KEY (meeting_id) REFERENCES meetings(id),
  UNIQUE KEY uk_minutes_meeting (meeting_id),
  CHECK (status IN ('DRAFT','PUBLISHED')),
  CHECK (status <> 'PUBLISHED' OR published_version_number IS NOT NULL),
  CHECK (published_version_number IS NULL OR published_version_number <= latest_version_number),
  INDEX idx_minutes_expiry (purged_at, expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Phiên bản không bị sửa sau khi tạo (BR-SUM-03).
CREATE TABLE minutes_versions (
  id CHAR(36) PRIMARY KEY,
  minutes_id CHAR(36) NOT NULL,
  version_number INT NOT NULL,
  source VARCHAR(4) NOT NULL,                 -- AI, HOST
  created_by CHAR(36) NULL,                   -- NULL với nguồn AI
  content JSON NOT NULL,                      -- MinutesContent trong OpenAPI, trừ actionItemIds
  ai_generation INT NULL,                     -- summary.generated.generation; dedup theo (minutes_id, ai_generation)
  ai_job_id CHAR(36) NULL,
  ai_prompt_version VARCHAR(30) NULL,
  created_at DATETIME(6) NOT NULL,
  FOREIGN KEY (minutes_id) REFERENCES minutes(id) ON DELETE CASCADE,
  UNIQUE KEY uk_minutes_versions_number (minutes_id, version_number),
  UNIQUE KEY uk_minutes_versions_generation (minutes_id, ai_generation),
  CHECK (source IN ('AI','HOST')),
  CHECK (version_number >= 1),
  CHECK ((source = 'AI') = (ai_generation IS NOT NULL)),
  CHECK (source = 'AI' OR created_by IS NOT NULL)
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

CREATE TABLE processed_events (
  id CHAR(36) PRIMARY KEY,
  event_type VARCHAR(100) NOT NULL,
  processed_at DATETIME(6) NOT NULL,
  INDEX idx_processed_events_time (processed_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
