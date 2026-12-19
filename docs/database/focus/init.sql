-- meetmate_focus: schema tham chiếu của focus-service (V1__init.sql).
-- Không lưu tên cửa sổ, tên tiến trình hay hình ảnh camera (C05). Cảnh báo chỉ mang khóa danh mục.

-- Cấu hình admin, một dòng (UC-ADM-03, hạn giải trình theo UC-ADM-04). Ngưỡng của mức chỉ chép vào cuộc họp lúc meeting.started.
CREATE TABLE focus_settings (
  config_key VARCHAR(30) PRIMARY KEY,         -- 'global'
  levels JSON NOT NULL,                       -- {"LIGHT": {"S1_OFF_MEETING_APP": {"nudgeAfterSeconds": .., "warnAfterSeconds": ..}, ..}, "MEDIUM": .., "STRICT": ..}
  dispute_window_days INT NOT NULL DEFAULT 7,
  review_window_days INT NOT NULL DEFAULT 7,
  catalog_version INT NOT NULL DEFAULT 1,     -- tăng mỗi lần danh mục ứng dụng đổi; desktop so với bản cache
  updated_by CHAR(36) NULL,                   -- NULL với dòng seed
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  version BIGINT NOT NULL DEFAULT 0,
  CHECK (config_key = 'global'),
  CHECK (dispute_window_days BETWEEN 3 AND 14),
  CHECK (review_window_days BETWEEN 3 AND 14)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Danh mục ứng dụng desktop dùng để phân loại cửa sổ ngay trên máy (BR-FOCUS-02).
CREATE TABLE app_catalog_items (
  item_key VARCHAR(50) PRIMARY KEY,           -- youtube, figma, ...
  display_name VARCHAR(100) NOT NULL,
  category VARCHAR(16) NOT NULL,
  process_names JSON NOT NULL,                -- tối đa 20 chuỗi
  window_title_keywords JSON NOT NULL,        -- tối đa 20 chuỗi
  is_system BOOLEAN NOT NULL DEFAULT FALSE,   -- mục nhóm MEETING có sẵn, không xóa được
  active BOOLEAN NOT NULL DEFAULT TRUE,       -- xóa mục là đặt FALSE, để cảnh báo cũ vẫn hiện được tên
  updated_by CHAR(36) NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  version BIGINT NOT NULL DEFAULT 0,
  CHECK (REGEXP_LIKE(item_key, '^[a-z0-9-]{2,50}$', 'c')),
  CHECK (category IN ('MEETING','WORK','SOCIAL','VIDEO','GAME','OTHER')),
  CHECK (JSON_LENGTH(process_names) <= 20),
  CHECK (JSON_LENGTH(window_title_keywords) <= 20),
  CHECK (is_system = FALSE OR active = TRUE),
  INDEX idx_app_catalog_items_category (active, category)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Chính sách đã khóa của cuộc họp, tạo khi nhận meeting.started (BR-FOCUS-01). Không đổi sau đó.
CREATE TABLE meeting_focus_policies (
  meeting_id CHAR(36) PRIMARY KEY,
  team_id CHAR(36) NOT NULL,
  host_id CHAR(36) NOT NULL,
  meeting_title VARCHAR(200) NOT NULL,
  meeting_started_at DATETIME(6) NOT NULL,
  meeting_ended_at DATETIME(6) NULL,          -- từ meeting.ended
  meeting_pauses JSON NULL,                   -- từ meeting.ended: [{"pausedAtMs": .., "resumedAtMs": ..}]; thêm ở V3__meeting_pauses.sql
  meeting_status VARCHAR(10) NOT NULL DEFAULT 'LIVE',  -- LIVE, PAUSED, ENDED; chặn mở phiên khi đã ENDED
  enabled BOOLEAN NOT NULL,
  level VARCHAR(10) NOT NULL,
  camera_enabled BOOLEAN NOT NULL,
  enabled_signals JSON NOT NULL,              -- ["S1_OFF_MEETING_APP", ...]; không có S2, S3 khi tắt camera
  thresholds JSON NOT NULL,                   -- ngưỡng của mức, chép từ focus_settings.levels
  app_exceptions JSON NOT NULL,               -- khóa mục danh mục
  live_sequence INT NOT NULL DEFAULT 0,       -- sequence của focus.live-status
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  version BIGINT NOT NULL DEFAULT 0,
  CHECK (level IN ('LIGHT','MEDIUM','STRICT')),
  CHECK (meeting_status IN ('LIVE','PAUSED','ENDED')),
  CHECK (meeting_status <> 'ENDED' OR meeting_ended_at IS NOT NULL),
  INDEX idx_meeting_focus_policies_team (team_id, meeting_started_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Mỗi người một phiên mỗi cuộc họp. Vào lại phòng thì mở lại phiên cũ.
CREATE TABLE focus_sessions (
  id CHAR(36) PRIMARY KEY,
  meeting_id CHAR(36) NOT NULL,
  user_id CHAR(36) NOT NULL,
  display_name VARCHAR(50) NOT NULL,          -- lấy từ meeting-service lúc mở phiên
  status VARCHAR(12) NOT NULL DEFAULT 'ACTIVE',
  unavailable_signals JSON NOT NULL,          -- tín hiệu máy này không đo được, ví dụ không có camera
  app_version VARCHAR(30) NULL,
  opened_at DATETIME(6) NOT NULL,
  last_activated_at DATETIME(6) NOT NULL,     -- mốc bắt đầu khoảng ACTIVE hiện tại
  closed_at DATETIME(6) NULL,
  close_reason VARCHAR(16) NULL,              -- CLIENT_CLOSED, PARTICIPANT_LEFT, MEETING_ENDED
  monitored_seconds INT NOT NULL DEFAULT 0,   -- cộng dồn mỗi khi rời trạng thái ACTIVE
  self_paused_seconds INT NOT NULL DEFAULT 0,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  version BIGINT NOT NULL DEFAULT 0,
  FOREIGN KEY (meeting_id) REFERENCES meeting_focus_policies(meeting_id),
  UNIQUE KEY uk_focus_sessions_user (meeting_id, user_id),
  CHECK (status IN ('ACTIVE','SELF_PAUSED','CLOSED')),
  CHECK (close_reason IS NULL OR close_reason IN ('CLIENT_CLOSED','PARTICIPANT_LEFT','MEETING_ENDED')),
  CHECK (status <> 'CLOSED' OR closed_at IS NOT NULL),
  CHECK (monitored_seconds >= 0 AND self_paused_seconds >= 0),
  INDEX idx_focus_sessions_user (user_id, opened_at),
  INDEX idx_focus_sessions_status (meeting_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Khoảng phiên không được giám sát: tự tạm dừng (UC-FOCUS-02 A1, BR-FOCUS-08) hoặc rời phòng rồi vào lại.
CREATE TABLE focus_self_pauses (
  id CHAR(36) PRIMARY KEY,
  session_id CHAR(36) NOT NULL,
  kind VARCHAR(10) NOT NULL DEFAULT 'SELF',   -- SELF: tự tạm dừng; ABSENT: từ closed_at cũ tới lúc mở lại; thêm ở V4__self_pause_kind.sql
  paused_at DATETIME(6) NOT NULL,
  resumed_at DATETIME(6) NULL,
  open_slot CHAR(36) GENERATED ALWAYS AS (CASE WHEN resumed_at IS NULL THEN session_id END) STORED,
  -- Không CASCADE: MySQL cấm CASCADE trên cột gốc của generated column STORED. Job dọn xóa bảng này trước focus_sessions.
  FOREIGN KEY (session_id) REFERENCES focus_sessions(id),
  UNIQUE KEY uk_focus_self_pauses_open (open_slot),
  CONSTRAINT ck_focus_self_pauses_kind CHECK (kind IN ('SELF','ABSENT')),
  CONSTRAINT ck_focus_self_pauses_absent CHECK (kind <> 'ABSENT' OR resumed_at IS NOT NULL),
  CHECK (resumed_at IS NULL OR resumed_at >= paused_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE focus_warnings (
  id CHAR(36) PRIMARY KEY,
  session_id CHAR(36) NOT NULL,
  meeting_id CHAR(36) NOT NULL,               -- lặp lại từ session để query theo cuộc họp
  user_id CHAR(36) NOT NULL,
  client_event_id CHAR(36) NOT NULL,          -- desktop sinh; gửi lại sau mất mạng không tạo cảnh báo thứ hai
  signal_type VARCHAR(20) NOT NULL,
  app_category VARCHAR(16) NULL,              -- chỉ với S1
  catalog_item_key VARCHAR(50) NULL,
  started_at DATETIME(6) NOT NULL,            -- lúc tín hiệu bắt đầu, không phải lúc vượt ngưỡng
  ended_at DATETIME(6) NULL,
  auto_ended BOOLEAN NOT NULL DEFAULT FALSE,  -- ended_at do server đặt lúc đóng phiên; thêm ở V5__warning_auto_ended.sql
  offset_ms BIGINT NOT NULL,                  -- started_at trừ meeting_started_at
  confidence DECIMAL(4,3) NOT NULL,
  status VARCHAR(12) NOT NULL DEFAULT 'RAISED',
  acknowledged_at DATETIME(6) NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  version BIGINT NOT NULL DEFAULT 0,
  duration_sec INT GENERATED ALWAYS AS (
    CASE WHEN ended_at IS NOT NULL THEN TIMESTAMPDIFF(SECOND, started_at, ended_at) END) STORED,
  FOREIGN KEY (session_id) REFERENCES focus_sessions(id) ON DELETE CASCADE,
  UNIQUE KEY uk_focus_warnings_client_event (session_id, client_event_id),
  CHECK (signal_type IN ('S1_OFF_MEETING_APP','S2_ABSENT','S3_NOT_LOOKING','S4_IDLE_SILENT')),
  CHECK (app_category IS NULL OR app_category IN ('MEETING','WORK','SOCIAL','VIDEO','GAME','OTHER')),
  CHECK (signal_type = 'S1_OFF_MEETING_APP' OR (app_category IS NULL AND catalog_item_key IS NULL)),
  CHECK (status IN ('RAISED','ACKNOWLEDGED','DISPUTED','UPHELD','DISMISSED')),
  CHECK (confidence BETWEEN 0 AND 1),
  CHECK (ended_at IS NULL OR ended_at >= started_at),
  CONSTRAINT ck_focus_warnings_auto_ended CHECK (auto_ended = FALSE OR ended_at IS NOT NULL),
  CHECK (offset_ms >= 0),
  INDEX idx_focus_warnings_meeting (meeting_id, user_id, started_at),
  INDEX idx_focus_warnings_open (meeting_id, ended_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Mỗi cảnh báo tối đa một giải trình (BR-FOCUS-04).
CREATE TABLE warning_disputes (
  warning_id CHAR(36) PRIMARY KEY,
  meeting_id CHAR(36) NOT NULL,
  user_id CHAR(36) NOT NULL,
  reason VARCHAR(1000) NOT NULL,
  submitted_at DATETIME(6) NOT NULL,
  decision VARCHAR(8) NULL,                   -- UPHOLD, DISMISS; NULL khi chưa xử lý
  response VARCHAR(500) NULL,
  resolved_by CHAR(36) NULL,
  resolved_at DATETIME(6) NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  version BIGINT NOT NULL DEFAULT 0,
  FOREIGN KEY (warning_id) REFERENCES focus_warnings(id) ON DELETE CASCADE,
  CHECK (CHAR_LENGTH(reason) >= 10),
  CHECK (decision IS NULL OR decision IN ('UPHOLD','DISMISS')),
  CHECK ((decision IS NULL) = (resolved_at IS NULL)),
  CHECK (decision IS NULL OR resolved_by IS NOT NULL),
  INDEX idx_warning_disputes_pending (meeting_id, decision)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Báo cáo cuộc họp, tạo sau meeting.ended (UC-FOCUS-05). Dòng này không bị xóa: giữ số liệu không tên.
CREATE TABLE focus_reports (
  meeting_id CHAR(36) PRIMARY KEY,
  generated_at DATETIME(6) NOT NULL,
  dispute_deadline DATETIME(6) NOT NULL,      -- generated_at cộng dispute_window_days
  review_deadline DATETIME(6) NOT NULL,       -- dispute_deadline cộng review_window_days
  anonymous_summary JSON NULL,                -- AnonymousSummary; ghi lúc xóa dữ liệu từng người
  purged_at DATETIME(6) NULL,                 -- đã xóa cảnh báo, giải trình, báo cáo từng người (BR-FOCUS-05)
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  FOREIGN KEY (meeting_id) REFERENCES meeting_focus_policies(meeting_id),
  CHECK (dispute_deadline > generated_at),
  CHECK (review_deadline >= dispute_deadline),
  CHECK (purged_at IS NULL OR anonymous_summary IS NOT NULL),
  INDEX idx_focus_reports_purge (purged_at, review_deadline)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Số liệu từng người trong báo cáo. Bị xóa cùng cảnh báo khi hết review_deadline.
CREATE TABLE focus_participant_reports (
  id CHAR(36) PRIMARY KEY,
  meeting_id CHAR(36) NOT NULL,
  user_id CHAR(36) NOT NULL,
  display_name VARCHAR(50) NOT NULL,
  monitored_seconds INT NOT NULL,
  self_paused_seconds INT NOT NULL,
  focus_ratio DECIMAL(4,3) NOT NULL,
  warning_counts JSON NOT NULL,               -- {"S1_OFF_MEETING_APP": 2, ...}
  distracted_seconds JSON NOT NULL,           -- {"S1_OFF_MEETING_APP": 260, ...}
  unavailable_signals JSON NOT NULL,
  created_at DATETIME(6) NOT NULL,
  FOREIGN KEY (meeting_id) REFERENCES focus_reports(meeting_id) ON DELETE CASCADE,
  UNIQUE KEY uk_focus_participant_reports_user (meeting_id, user_id),
  CHECK (focus_ratio BETWEEN 0 AND 1),
  CHECK (monitored_seconds >= 0 AND self_paused_seconds >= 0),
  INDEX idx_focus_participant_reports_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Nhật ký thao tác admin trên cấu hình và danh mục (BR-ADM-03). Chỉ thêm.
CREATE TABLE admin_audit_logs (
  id CHAR(36) PRIMARY KEY,
  admin_id CHAR(36) NOT NULL,
  action VARCHAR(30) NOT NULL,                -- SETTINGS_UPDATED, CATALOG_ITEM_CREATED, CATALOG_ITEM_UPDATED, CATALOG_ITEM_DELETED
  target_key VARCHAR(50) NOT NULL,            -- 'global' hoặc item_key
  details JSON NULL,                          -- giá trị trước và sau
  created_at DATETIME(6) NOT NULL,
  CHECK (action IN ('SETTINGS_UPDATED','CATALOG_ITEM_CREATED','CATALOG_ITEM_UPDATED','CATALOG_ITEM_DELETED')),
  INDEX idx_admin_audit_logs_time (created_at)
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
