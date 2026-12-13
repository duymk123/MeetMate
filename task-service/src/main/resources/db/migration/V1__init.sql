-- Chép từ docs/database/task/init.sql. Sửa schema sau này: thêm V2__..., không sửa file này khi đã chạy.
-- meetmate_task: schema tham chiếu của task-service (V1__init.sql).

CREATE TABLE tasks (
  id CHAR(36) PRIMARY KEY,
  team_id CHAR(36) NOT NULL,
  team_name VARCHAR(100) NOT NULL,            -- chụp lúc tạo việc
  title VARCHAR(200) NOT NULL,
  description VARCHAR(2000) NULL,
  status VARCHAR(12) NOT NULL,                -- SUGGESTED với việc AI, OPEN với việc tạo tay
  priority VARCHAR(6) NOT NULL DEFAULT 'MEDIUM',
  assignee_id CHAR(36) NULL,
  due_at DATETIME(6) NULL,
  origin VARCHAR(10) NOT NULL,                -- MANUAL, AI (aiExtracted trong OpenAPI)
  created_by CHAR(36) NULL,                   -- NULL với việc AI trích xuất
  -- Cuộc họp nguồn, chụp lúc tạo; dùng làm trường chung của các topic task.*
  meeting_id CHAR(36) NULL,
  meeting_title VARCHAR(200) NULL,
  meeting_started_at DATETIME(6) NULL,
  meeting_host_id CHAR(36) NULL,
  -- Khóa idempotent khi xử lý actionitems.extracted: (meeting_id, ai_generation, ai_item_key)
  ai_generation INT NULL,
  ai_item_key VARCHAR(50) NULL,
  reviewed_by CHAR(36) NULL,                  -- chủ trì chấp nhận hoặc từ chối việc gợi ý
  reviewed_at DATETIME(6) NULL,
  started_at DATETIME(6) NULL,
  completed_at DATETIME(6) NULL,
  cancelled_at DATETIME(6) NULL,
  -- Nhắc hạn (V13): đặt khi đã gửi, đặt lại NULL khi due_at đổi
  due_soon_notified_at DATETIME(6) NULL,
  overdue_notified_at DATETIME(6) NULL,
  idempotency_key VARCHAR(100) NULL,
  request_hash CHAR(64) NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  version BIGINT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_tasks_ai_item (meeting_id, ai_generation, ai_item_key),
  UNIQUE KEY uk_tasks_idempotency (created_by, idempotency_key),
  CHECK (status IN ('SUGGESTED','OPEN','IN_PROGRESS','DONE','REJECTED','CANCELLED')),
  CHECK (priority IN ('LOW','MEDIUM','HIGH')),
  CHECK (origin IN ('MANUAL','AI')),
  CHECK (CHAR_LENGTH(title) BETWEEN 3 AND 200),
  CHECK (origin = 'MANUAL' OR (meeting_id IS NOT NULL AND ai_generation IS NOT NULL AND ai_item_key IS NOT NULL)),
  CHECK (origin = 'AI' OR (created_by IS NOT NULL AND ai_generation IS NULL)),
  CHECK (status <> 'SUGGESTED' OR origin = 'AI'),
  CHECK (status <> 'DONE' OR completed_at IS NOT NULL),
  CHECK (status <> 'CANCELLED' OR cancelled_at IS NOT NULL),
  CHECK ((meeting_id IS NULL) = (meeting_title IS NULL)),
  INDEX idx_tasks_team (team_id, status, due_at),
  INDEX idx_tasks_assignee (assignee_id, status, due_at),
  INDEX idx_tasks_meeting (meeting_id, status),
  INDEX idx_tasks_due (status, due_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Bằng chứng của việc AI trích xuất (BR-TASK-02). Giữ cả khi phiên âm đã bị xóa.
CREATE TABLE task_sources (
  task_id CHAR(36) PRIMARY KEY,
  meeting_id CHAR(36) NOT NULL,
  ai_job_id CHAR(36) NOT NULL,
  prompt_version VARCHAR(30) NOT NULL,
  segment_ids JSON NOT NULL,                  -- ["uuid", ...], ít nhất một
  quote VARCHAR(2000) NOT NULL,
  speaker_name VARCHAR(50) NOT NULL,
  start_ms BIGINT NOT NULL,
  confidence DECIMAL(4,3) NOT NULL,
  suggested_assignee_id CHAR(36) NULL,        -- AI gợi ý; khác assignee_id nếu người đó không còn trong nhóm
  suggested_assignee_name VARCHAR(50) NULL,
  original_due_text VARCHAR(200) NULL,
  created_at DATETIME(6) NOT NULL,
  FOREIGN KEY (task_id) REFERENCES tasks(id) ON DELETE CASCADE,
  CHECK (confidence BETWEEN 0 AND 1),
  CHECK (start_ms >= 0),
  CHECK (JSON_LENGTH(segment_ids) >= 1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Lịch sử thay đổi và ghi chú tiến độ (UC-TASK-05, UC-TASK-06). Chỉ thêm.
CREATE TABLE task_history (
  id CHAR(36) PRIMARY KEY,
  task_id CHAR(36) NOT NULL,
  kind VARCHAR(16) NOT NULL,                  -- CREATED, FIELD_CHANGED, STATUS_CHANGED, NOTE
  field VARCHAR(16) NULL,
  old_value VARCHAR(2000) NULL,
  new_value VARCHAR(2000) NULL,
  note VARCHAR(1000) NULL,
  changed_by CHAR(36) NULL,                   -- NULL khi hệ thống đổi (người phụ trách rời nhóm)
  changed_at DATETIME(6) NOT NULL,
  FOREIGN KEY (task_id) REFERENCES tasks(id) ON DELETE CASCADE,
  CHECK (kind IN ('CREATED','FIELD_CHANGED','STATUS_CHANGED','NOTE')),
  CHECK (field IS NULL OR field IN ('title','description','assigneeId','dueAt','priority','status')),
  CHECK (kind NOT IN ('FIELD_CHANGED','STATUS_CHANGED') OR field IS NOT NULL),
  CHECK (kind <> 'NOTE' OR note IS NOT NULL),
  INDEX idx_task_history_task (task_id, changed_at)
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
