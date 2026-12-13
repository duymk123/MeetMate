-- Chép từ docs/database/notification/init.sql. Sửa schema sau này: thêm V2__..., không sửa file này khi đã chạy.
-- meetmate_notification: schema tham chiếu của notification-service (V1__init.sql).
-- Service chỉ nhận Kafka, không phát, nên không có outbox_events.

-- Bản sao email và tên người dùng, dựng từ user.registered; thiếu thì gọi auth-service /internal/users/batch.
CREATE TABLE user_directory (
  user_id CHAR(36) PRIMARY KEY,
  email VARCHAR(254) NOT NULL,
  display_name VARCHAR(50) NOT NULL,
  synced_at DATETIME(6) NOT NULL,
  CHECK (email = LOWER(email) COLLATE utf8mb4_bin),
  INDEX idx_user_directory_email (email)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Thông báo trong app. Không chứa nội dung phiên âm (BR-NOTI-03). Xóa sau 90 ngày (V16).
CREATE TABLE notifications (
  id CHAR(36) PRIMARY KEY,
  user_id CHAR(36) NOT NULL,
  type VARCHAR(30) NOT NULL,
  title VARCHAR(200) NOT NULL,
  body VARCHAR(500) NOT NULL,
  link VARCHAR(300) NOT NULL,                 -- meetmate://...
  team_id CHAR(36) NULL,
  meeting_id CHAR(36) NULL,
  task_id CHAR(36) NULL,
  source_message_id CHAR(36) NOT NULL,        -- messageId Kafka sinh ra thông báo
  read_at DATETIME(6) NULL,
  created_at DATETIME(6) NOT NULL,
  expires_at DATETIME(6) NOT NULL,            -- created_at cộng 90 ngày
  -- Một message sinh tối đa một thông báo cho mỗi người nhận và loại
  UNIQUE KEY uk_notifications_source (source_message_id, user_id, type),
  CHECK (type IN ('TEAM_INVITED','TEAM_MEMBER_JOINED','TEAM_MEMBER_REMOVED',
    'MEETING_SCHEDULED','MEETING_UPDATED','MEETING_CANCELLED','MEETING_REMINDER','MEETING_STARTED',
    'MINUTES_DRAFT_READY','PROCESSING_FAILED','MINUTES_PUBLISHED',
    'TASKS_SUGGESTED','TASK_ASSIGNED','TASK_DONE','TASK_DUE_SOON','TASK_OVERDUE',
    'FOCUS_REPORT_READY','FOCUS_DISPUTE_SUBMITTED','FOCUS_DISPUTE_RESOLVED')),
  CHECK (expires_at > created_at),
  INDEX idx_notifications_user (user_id, created_at),
  INDEX idx_notifications_unread (user_id, read_at),
  INDEX idx_notifications_expiry (expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Chỉ lưu loại người dùng đã đổi khác mặc định. Không có dòng thì dùng mặc định trong bảng của 08-notification.md.
CREATE TABLE notification_preferences (
  user_id CHAR(36) NOT NULL,
  type VARCHAR(30) NOT NULL,
  email_enabled BOOLEAN NOT NULL,
  os_notification_enabled BOOLEAN NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  PRIMARY KEY (user_id, type),
  CHECK (type <> 'TEAM_INVITED' OR email_enabled = TRUE)  -- email lời mời nhóm không tắt được
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Hàng đợi email, gửi và thử lại có backoff (BR-NOTI-04). Lời mời nhóm tới email chưa có tài khoản không có user_id.
CREATE TABLE email_deliveries (
  id CHAR(36) PRIMARY KEY,
  notification_id CHAR(36) NULL,
  user_id CHAR(36) NULL,
  to_email VARCHAR(254) NOT NULL,
  type VARCHAR(30) NOT NULL,
  template_key VARCHAR(50) NOT NULL,          -- tên file template Thymeleaf trong resources/templates/email
  template_data JSON NOT NULL,                -- giá trị điền vào template, đã định dạng giờ theo múi giờ nhóm
  source_message_id CHAR(36) NOT NULL,
  status VARCHAR(10) NOT NULL DEFAULT 'PENDING',
  attempts INT NOT NULL DEFAULT 0,
  next_attempt_at DATETIME(6) NOT NULL,
  last_error VARCHAR(500) NULL,               -- mã lỗi SMTP, không chứa nội dung email
  sent_at DATETIME(6) NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  FOREIGN KEY (notification_id) REFERENCES notifications(id) ON DELETE SET NULL,
  UNIQUE KEY uk_email_deliveries_source (source_message_id, to_email, type),
  CHECK (status IN ('PENDING','SENT','FAILED')),
  CHECK (attempts BETWEEN 0 AND 5),
  CHECK (status <> 'SENT' OR sent_at IS NOT NULL),
  INDEX idx_email_deliveries_due (status, next_attempt_at),
  INDEX idx_email_deliveries_time (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Lịch nhắc họp 15 phút trước giờ (MEETING_REMINDER), dựng từ meeting.scheduled, meeting.updated, meeting.cancelled.
CREATE TABLE meeting_reminders (
  meeting_id CHAR(36) PRIMARY KEY,
  meeting_version BIGINT NOT NULL,            -- bỏ message có meetingVersion nhỏ hơn
  team_id CHAR(36) NOT NULL,
  title VARCHAR(200) NOT NULL,
  timezone VARCHAR(64) NOT NULL,
  scheduled_start_at DATETIME(6) NOT NULL,
  remind_at DATETIME(6) NOT NULL,             -- scheduled_start_at trừ 15 phút
  recipient_ids JSON NOT NULL,                -- người được mời, trừ người bị bỏ
  status VARCHAR(10) NOT NULL DEFAULT 'PENDING',
  sent_at DATETIME(6) NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  CHECK (status IN ('PENDING','SENT','CANCELLED','SKIPPED')),
  CHECK (remind_at <= scheduled_start_at),
  INDEX idx_meeting_reminders_due (status, remind_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE processed_events (
  id CHAR(36) PRIMARY KEY,
  event_type VARCHAR(100) NOT NULL,
  processed_at DATETIME(6) NOT NULL,
  INDEX idx_processed_events_time (processed_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
