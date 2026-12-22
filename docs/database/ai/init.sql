-- meetmate_ai: schema tham chiếu của ai-service (Python, migration bằng Alembic; bản đầu tiên chạy đúng file này).
-- Audio nằm trên MinIO, bảng chỉ giữ object key. Không log nội dung phiên âm, câu hỏi, câu trả lời (P13).

-- Cấu hình AI và thời gian lưu audio, một dòng (UC-ADM-02, UC-ADM-04). API key nằm trong biến môi trường (BR-ADM-02).
CREATE TABLE ai_settings (
  config_key VARCHAR(30) PRIMARY KEY,         -- 'global'
  external_enabled BOOLEAN NOT NULL,
  external_provider VARCHAR(30) NULL,
  external_model VARCHAR(100) NULL,
  external_last_test JSON NULL,               -- LlmTestResult của lần gọi thử gần nhất
  internal_enabled BOOLEAN NOT NULL,
  internal_base_url VARCHAR(300) NULL,
  internal_model VARCHAR(100) NULL,
  internal_last_test JSON NULL,
  stt_model VARCHAR(50) NOT NULL,
  summary_prompt_version VARCHAR(30) NOT NULL,
  extraction_prompt_version VARCHAR(30) NOT NULL,
  audio_retention_days INT NOT NULL DEFAULT 7,
  updated_by CHAR(36) NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  version BIGINT NOT NULL DEFAULT 0,
  CHECK (config_key = 'global'),
  CHECK (audio_retention_days BETWEEN 0 AND 30),
  CHECK (external_enabled = FALSE OR (external_provider IS NOT NULL AND external_model IS NOT NULL)),
  CHECK (internal_enabled = FALSE OR (internal_base_url IS NOT NULL AND internal_model IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Prompt theo phiên bản. Phiên bản đã dùng không sửa, chỉ thêm phiên bản mới.
CREATE TABLE prompt_templates (
  prompt_version VARCHAR(30) PRIMARY KEY,     -- summary-v1, extraction-v1
  kind VARCHAR(12) NOT NULL,
  content MEDIUMTEXT NOT NULL,
  output_schema JSON NOT NULL,                -- JSON schema bắt LLM trả về
  created_at DATETIME(6) NOT NULL,
  CHECK (kind IN ('SUMMARY','EXTRACTION','QA'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Bản chụp cuộc họp từ meeting.started và meeting.ended, cùng mốc xóa dữ liệu.
CREATE TABLE meeting_contexts (
  meeting_id CHAR(36) PRIMARY KEY,
  meeting_version BIGINT NOT NULL,
  team_id CHAR(36) NOT NULL,
  host_id CHAR(36) NOT NULL,
  title VARCHAR(200) NOT NULL,
  timezone VARCHAR(64) NOT NULL,
  capture_mode VARCHAR(16) NOT NULL,
  llm_mode VARCHAR(16) NOT NULL,              -- giá trị đã chụp (BR-SUM-06)
  status VARCHAR(10) NOT NULL,                -- LIVE, PAUSED, ENDED
  started_at DATETIME(6) NOT NULL,
  ended_at DATETIME(6) NULL,
  participants JSON NULL,
  bookmarks JSON NULL,
  agenda JSON NULL,                           -- từ meeting.ended, đưa vào prompt tóm tắt
  recording_id CHAR(36) NULL,                 -- chỉ với IMPORT
  transcript_retention_days INT NULL,         -- từ meeting.ended
  audio_retention_days INT NULL,              -- đã chốt lúc bắt đầu, NULL nếu nhập file hoặc bản cũ
  CONSTRAINT chk_context_audio_days CHECK (audio_retention_days BETWEEN 0 AND 30),
  audio_expires_at DATETIME(6) NULL,
  transcript_expires_at DATETIME(6) NULL,
  audio_purged_at DATETIME(6) NULL,
  transcript_purged_at DATETIME(6) NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  CHECK (capture_mode IN ('PER_DEVICE','HOST_LOOPBACK','ROOM','IMPORT')),
  CHECK (llm_mode IN ('EXTERNAL_API','INTERNAL')),
  CHECK (status IN ('LIVE','PAUSED','ENDED')),
  CHECK (status <> 'ENDED' OR ended_at IS NOT NULL),
  INDEX idx_meeting_contexts_team (team_id, started_at),
  INDEX idx_meeting_contexts_audio_expiry (audio_purged_at, audio_expires_at),
  INDEX idx_meeting_contexts_transcript_expiry (transcript_purged_at, transcript_expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Một kết nối /ws/audio của một máy. Nối lại cùng clientSessionId thì dùng lại dòng và gửi tiếp từ last_acked_seq.
CREATE TABLE audio_streams (
  id CHAR(36) PRIMARY KEY,
  meeting_id CHAR(36) NOT NULL,
  user_id CHAR(36) NOT NULL,
  display_name VARCHAR(50) NOT NULL,
  client_session_id CHAR(36) NOT NULL,
  status VARCHAR(10) NOT NULL DEFAULT 'OPEN',
  last_acked_seq BIGINT NOT NULL DEFAULT -1,  -- seq uint32 của khung; -1 khi chưa nhận khung nào
  opened_at DATETIME(6) NOT NULL,
  last_frame_at DATETIME(6) NULL,
  closed_at DATETIME(6) NULL,
  close_code INT NULL,                        -- 1000, 4401, 4403, 4409, 4410, 4429, 4503
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  -- Mỗi người tối đa một luồng mở mỗi cuộc họp (close code 4409 khi mở luồng thứ hai)
  open_slot VARCHAR(73) GENERATED ALWAYS AS (
    CASE WHEN status = 'OPEN' THEN CONCAT(meeting_id, ':', user_id) END) STORED,
  -- Không CASCADE: MySQL cấm CASCADE trên cột gốc của generated column STORED.
  FOREIGN KEY (meeting_id) REFERENCES meeting_contexts(meeting_id),
  UNIQUE KEY uk_audio_streams_session (meeting_id, user_id, client_session_id),
  UNIQUE KEY uk_audio_streams_open (open_slot),
  CHECK (status IN ('OPEN','CLOSED')),
  CHECK (status <> 'CLOSED' OR closed_at IS NOT NULL)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Khúc audio đã ghép từ khung và lưu lên MinIO (UC-TRANS-01 bước 4).
CREATE TABLE audio_chunks (
  id CHAR(36) PRIMARY KEY,
  stream_id CHAR(36) NOT NULL,
  meeting_id CHAR(36) NOT NULL,
  seq_from BIGINT NOT NULL,
  seq_to BIGINT NOT NULL,
  start_ms BIGINT NOT NULL,                   -- capturedAtMs của khung đầu, quy về mốc started_at
  end_ms BIGINT NOT NULL,
  object_key VARCHAR(255) NOT NULL,           -- audio/<meetingId>/<streamId>/<seqFrom>.pcm
  size_bytes INT NOT NULL,
  transcribed BOOLEAN NOT NULL DEFAULT FALSE, -- FALSE khi STT chậm (A7); bước sau họp phiên âm bù
  created_at DATETIME(6) NOT NULL,
  FOREIGN KEY (stream_id) REFERENCES audio_streams(id) ON DELETE CASCADE,
  UNIQUE KEY uk_audio_chunks_seq (stream_id, seq_from),
  CHECK (seq_to >= seq_from),
  CHECK (end_ms > start_ms),
  INDEX idx_audio_chunks_meeting (meeting_id, start_ms),
  INDEX idx_audio_chunks_backlog (meeting_id, transcribed)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- File ghi âm nhập (UC-MEET-10). Gộp phiên tải lên (Upload) và bản ghi đã kiểm tra (Recording).
CREATE TABLE recordings (
  id CHAR(36) PRIMARY KEY,                    -- uploadId, cũng là recordingId
  owner_id CHAR(36) NOT NULL,
  team_id CHAR(36) NOT NULL,
  file_name VARCHAR(255) NOT NULL,
  content_type VARCHAR(30) NOT NULL,
  format VARCHAR(4) NOT NULL,
  size_bytes BIGINT NOT NULL,
  status VARCHAR(10) NOT NULL DEFAULT 'UPLOADING',
  object_key VARCHAR(255) NOT NULL,           -- recordings/<id>/<file>
  minio_upload_id VARCHAR(200) NULL,          -- multipart upload id của MinIO; NULL sau khi ghép xong
  part_size_bytes INT NOT NULL,
  total_parts INT NOT NULL,
  upload_expires_at DATETIME(6) NOT NULL,     -- tạo cộng 24 giờ
  duration_seconds INT NULL,                  -- đo sau khi ghép file
  failure_code VARCHAR(40) NULL,              -- UNSUPPORTED_FORMAT, RECORDING_TOO_LONG, UPLOAD_EXPIRED, ...
  meeting_id CHAR(36) NULL,                   -- đặt khi meeting-service tạo cuộc họp IMPORT, status sang USED
  idempotency_key VARCHAR(100) NULL,
  request_hash CHAR(64) NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  version BIGINT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_recordings_meeting (meeting_id),
  UNIQUE KEY uk_recordings_idempotency (owner_id, idempotency_key),
  CHECK (status IN ('UPLOADING','PROCESSING','READY','USED','FAILED')),
  CHECK (format IN ('mp3','wav','m4a','webm')),
  CHECK (size_bytes BETWEEN 1 AND 524288000),
  CHECK (duration_seconds IS NULL OR duration_seconds <= 14400),
  CHECK (status NOT IN ('READY','USED') OR duration_seconds IS NOT NULL),
  CHECK (status <> 'USED' OR meeting_id IS NOT NULL),
  CHECK (status <> 'FAILED' OR failure_code IS NOT NULL),
  INDEX idx_recordings_owner (owner_id, status, created_at),
  INDEX idx_recordings_expiry (status, upload_expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE recording_upload_parts (
  recording_id CHAR(36) NOT NULL,
  part_number INT NOT NULL,                   -- 1 đến total_parts
  etag VARCHAR(100) NOT NULL,
  size_bytes INT NOT NULL,
  received_at DATETIME(6) NOT NULL,
  PRIMARY KEY (recording_id, part_number),
  FOREIGN KEY (recording_id) REFERENCES recordings(id) ON DELETE CASCADE,
  CHECK (part_number >= 1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Nhãn người nói khi một máy thu nhiều người (HOST_LOOPBACK, ROOM, IMPORT). Chủ trì gán nhãn (UC-TRANS-04).
CREATE TABLE speaker_labels (
  id CHAR(36) PRIMARY KEY,
  meeting_id CHAR(36) NOT NULL,
  label VARCHAR(20) NOT NULL,                 -- SPEAKER_1
  assigned_user_id CHAR(36) NULL,
  guest_name VARCHAR(50) NULL,
  assigned_by CHAR(36) NULL,
  assigned_at DATETIME(6) NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  version BIGINT NOT NULL DEFAULT 0,
  FOREIGN KEY (meeting_id) REFERENCES meeting_contexts(meeting_id) ON DELETE CASCADE,
  UNIQUE KEY uk_speaker_labels_label (meeting_id, label),
  CHECK (assigned_user_id IS NULL OR guest_name IS NULL),
  CHECK (guest_name IS NULL OR CHAR_LENGTH(guest_name) BETWEEN 2 AND 50)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE transcript_segments (
  id CHAR(36) PRIMARY KEY,
  meeting_id CHAR(36) NOT NULL,
  stream_id CHAR(36) NULL,                    -- NULL với đoạn từ file nhập
  source VARCHAR(10) NOT NULL,                -- LIVE, BACKFILL (phiên âm bù sau họp), IMPORT
  start_ms BIGINT NOT NULL,
  end_ms BIGINT NOT NULL,
  -- Người nói: USER (luồng của một người, hoặc sửa tay), LABEL (chưa gán), GUEST (sửa tay thành khách)
  speaker_kind VARCHAR(5) NOT NULL,
  speaker_user_id CHAR(36) NULL,
  speaker_label VARCHAR(20) NULL,
  speaker_guest_name VARCHAR(50) NULL,
  text TEXT NOT NULL,
  confidence DECIMAL(4,3) NOT NULL,
  status VARCHAR(10) NOT NULL DEFAULT 'FINAL',  -- FINAL, DUPLICATE (tiếng lọt giữa các mic, UC-TRANS-01 A4)
  duplicate_of_id CHAR(36) NULL,             -- đoạn được giữ; không FK vì cả hai đoạn bị xóa cùng lúc theo cuộc họp
  edited BOOLEAN NOT NULL DEFAULT FALSE,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  version BIGINT NOT NULL DEFAULT 0,
  FOREIGN KEY (meeting_id) REFERENCES meeting_contexts(meeting_id) ON DELETE CASCADE,
  CHECK (source IN ('LIVE','BACKFILL','IMPORT')),
  CHECK (speaker_kind IN ('USER','LABEL','GUEST')),
  CHECK (speaker_kind <> 'USER' OR speaker_user_id IS NOT NULL),
  CHECK (speaker_kind <> 'LABEL' OR speaker_label IS NOT NULL),
  CHECK (speaker_kind <> 'GUEST' OR speaker_guest_name IS NOT NULL),
  CHECK (status IN ('FINAL','DUPLICATE')),
  CHECK (status <> 'DUPLICATE' OR duplicate_of_id IS NOT NULL),
  CHECK (confidence BETWEEN 0 AND 1),
  CHECK (start_ms >= 0 AND end_ms >= start_ms),
  INDEX idx_transcript_segments_time (meeting_id, status, start_ms),
  INDEX idx_transcript_segments_label (meeting_id, speaker_label),
  FULLTEXT INDEX ftx_transcript_segments_text (text) WITH PARSER ngram
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Lịch sử sửa đoạn (UC-TRANS-04). Chỉ thêm.
CREATE TABLE transcript_segment_edits (
  id CHAR(36) PRIMARY KEY,
  segment_id CHAR(36) NOT NULL,
  old_text TEXT NULL,                         -- NULL nếu lần sửa chỉ đổi người nói
  new_text TEXT NULL,
  old_speaker JSON NULL,                      -- {"kind": "LABEL", "label": "SPEAKER_1"}
  new_speaker JSON NULL,
  edited_by CHAR(36) NOT NULL,
  edited_at DATETIME(6) NOT NULL,
  FOREIGN KEY (segment_id) REFERENCES transcript_segments(id) ON DELETE CASCADE,
  CHECK (old_text IS NOT NULL OR old_speaker IS NOT NULL),
  INDEX idx_transcript_segment_edits_segment (segment_id, edited_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Một job mỗi cuộc họp; tạo lại (V11) dùng lại job và tăng generation.
CREATE TABLE processing_jobs (
  id CHAR(36) PRIMARY KEY,
  meeting_id CHAR(36) NOT NULL,
  status VARCHAR(12) NOT NULL DEFAULT 'PENDING',
  failure_reason VARCHAR(30) NULL,
  failed_stage VARCHAR(12) NULL,
  attempt INT NOT NULL DEFAULT 0,             -- lần thử của bước đang chạy, tối đa 3
  generation INT NOT NULL DEFAULT 1,          -- 1 cho lần đầu, tăng mỗi lần tạo lại
  reprocess_count INT NOT NULL DEFAULT 0,
  reextract_tasks BOOLEAN NOT NULL DEFAULT TRUE,  -- FALSE khi chủ trì tạo lại tóm tắt mà không trích xuất lại việc
  sequence INT NOT NULL DEFAULT 0,            -- sequence của processing.progressed, processing.failed
  transcription_progress DECIMAL(4,3) NULL,
  llm_mode VARCHAR(16) NOT NULL,
  started_at DATETIME(6) NULL,
  completed_at DATETIME(6) NULL,
  next_attempt_at DATETIME(6) NULL,           -- thử lại có backoff
  locked_by VARCHAR(100) NULL,                -- worker đang chạy job
  locked_until DATETIME(6) NULL,              -- worker chết thì worker khác nhận lại sau mốc này
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  version BIGINT NOT NULL DEFAULT 0,
  FOREIGN KEY (meeting_id) REFERENCES meeting_contexts(meeting_id),
  UNIQUE KEY uk_processing_jobs_meeting (meeting_id),
  CHECK (status IN ('PENDING','TRANSCRIBING','SUMMARIZING','EXTRACTING','COMPLETED','FAILED')),
  CHECK (failure_reason IS NULL OR failure_reason IN
    ('INSUFFICIENT_CONTENT','LLM_UNAVAILABLE','LLM_MODE_UNAVAILABLE','TRANSCRIPTION_FAILED','EXTRACTION_FAILED')),
  CHECK (failed_stage IS NULL OR failed_stage IN ('TRANSCRIBING','SUMMARIZING','EXTRACTING')),
  CHECK ((status = 'FAILED') = (failure_reason IS NOT NULL)),
  CHECK (attempt BETWEEN 0 AND 3),
  CHECK (reprocess_count BETWEEN 0 AND 5),
  CHECK (llm_mode IN ('EXTERNAL_API','INTERNAL')),
  INDEX idx_processing_jobs_queue (status, next_attempt_at),
  INDEX idx_processing_jobs_stats (completed_at, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Kết quả LLM đã kiểm schema, trước khi phát Kafka. Xóa cùng phiên âm.
CREATE TABLE ai_results (
  id CHAR(36) PRIMARY KEY,
  job_id CHAR(36) NOT NULL,
  meeting_id CHAR(36) NOT NULL,
  kind VARCHAR(12) NOT NULL,                  -- SUMMARY, EXTRACTION
  generation INT NOT NULL,
  prompt_version VARCHAR(30) NOT NULL,
  llm_mode VARCHAR(16) NOT NULL,
  model VARCHAR(100) NOT NULL,
  output JSON NOT NULL,
  input_tokens INT NULL,
  output_tokens INT NULL,
  latency_ms INT NULL,
  created_at DATETIME(6) NOT NULL,
  FOREIGN KEY (job_id) REFERENCES processing_jobs(id) ON DELETE CASCADE,
  FOREIGN KEY (prompt_version) REFERENCES prompt_templates(prompt_version),
  UNIQUE KEY uk_ai_results_generation (meeting_id, kind, generation),
  CHECK (kind IN ('SUMMARY','EXTRACTION')),
  CHECK (llm_mode IN ('EXTERNAL_API','INTERNAL'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Hạn mức hỏi đáp (UC-SUM-07, V15): 20 câu mỗi người mỗi cuộc họp mỗi ngày.
-- Chỉ đếm số câu. Không lưu câu hỏi, câu trả lời, đoạn tìm được (V15).
CREATE TABLE qa_usage (
  meeting_id CHAR(36) NOT NULL,
  user_id CHAR(36) NOT NULL,
  usage_date DATE NOT NULL,                   -- ngày theo múi giờ nhóm
  question_count INT NOT NULL DEFAULT 0,
  updated_at DATETIME(6) NOT NULL,
  PRIMARY KEY (meeting_id, user_id, usage_date),
  FOREIGN KEY (meeting_id) REFERENCES meeting_contexts(meeting_id) ON DELETE CASCADE,
  CHECK (question_count BETWEEN 0 AND 20),
  INDEX idx_qa_usage_date (usage_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Nhật ký đổi cấu hình AI (BR-ADM-03). Chỉ thêm.
CREATE TABLE admin_audit_logs (
  id CHAR(36) PRIMARY KEY,
  admin_id CHAR(36) NOT NULL,
  action VARCHAR(30) NOT NULL,                -- SETTINGS_UPDATED, LLM_TESTED
  details JSON NULL,                          -- giá trị trước và sau, không có API key
  created_at DATETIME(6) NOT NULL,
  CHECK (action IN ('SETTINGS_UPDATED','LLM_TESTED')),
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

-- Revision 0002: mốc thu âm còn dùng khi client nối lại, kể cả sau khi ai-service khởi động lại.
CREATE TABLE audio_state_boundaries (
  meeting_id CHAR(36) NOT NULL,
  meeting_version BIGINT NOT NULL,
  offset_ms BIGINT NOT NULL,
  state VARCHAR(10) NOT NULL,
  PRIMARY KEY (meeting_id, meeting_version)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
