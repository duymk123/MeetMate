# meetmate_ai

Schema: [init.sql](init.sql). Use case: [04-transcript.md](../../use-cases/04-transcript.md), [05-minutes.md](../../use-cases/05-minutes.md), UC-TASK-01, UC-MEET-10, UC-ADM-02, UC-ADM-04. API: [ai-service-openapi.yaml](../../api/ai-service-openapi.yaml).

ai-service viết bằng Python (FastAPI, SQLAlchemy). Migration dùng Alembic thay cho Flyway; revision đầu tiên chạy đúng `init.sql`. Quy ước kiểu dữ liệu giống các service Java.

```mermaid
erDiagram
    meeting_contexts ||--o{ audio_streams : has
    audio_streams ||--o{ audio_chunks : stores
    meeting_contexts ||--o{ transcript_segments : has
    transcript_segments ||--o{ transcript_segment_edits : has
    meeting_contexts ||--o{ speaker_labels : has
    meeting_contexts ||--o| processing_jobs : has
    processing_jobs ||--o{ ai_results : produces
    prompt_templates ||--o{ ai_results : uses
    meeting_contexts ||--o{ qa_usage : counts
    recordings ||--o{ recording_upload_parts : has
    meeting_contexts {
        CHAR36 meeting_id PK
        VARCHAR capture_mode
        VARCHAR llm_mode
        VARCHAR status
        DATETIME transcript_expires_at
        DATETIME audio_expires_at
    }
    audio_streams {
        CHAR36 id PK
        CHAR36 meeting_id FK
        CHAR36 user_id
        CHAR36 client_session_id
        BIGINT last_acked_seq
    }
    audio_chunks {
        CHAR36 id PK
        CHAR36 stream_id FK
        BIGINT start_ms
        VARCHAR object_key
        BOOLEAN transcribed
    }
    transcript_segments {
        CHAR36 id PK
        CHAR36 meeting_id FK
        BIGINT start_ms
        VARCHAR speaker_kind
        TEXT text
        VARCHAR status
    }
    transcript_segment_edits {
        CHAR36 id PK
        CHAR36 segment_id FK
    }
    speaker_labels {
        CHAR36 id PK
        CHAR36 meeting_id FK
        VARCHAR label
        CHAR36 assigned_user_id
    }
    processing_jobs {
        CHAR36 id PK
        CHAR36 meeting_id FK
        VARCHAR status
        INT generation
        INT sequence
    }
    ai_results {
        CHAR36 id PK
        CHAR36 job_id FK
        VARCHAR kind
        INT generation
    }
    prompt_templates {
        VARCHAR prompt_version PK
        VARCHAR kind
    }
    qa_usage {
        CHAR36 meeting_id PK
        CHAR36 user_id PK
        DATE usage_date PK
        INT question_count
    }
    recordings {
        CHAR36 id PK
        CHAR36 owner_id
        VARCHAR status
        CHAR36 meeting_id
    }
    recording_upload_parts {
        CHAR36 recording_id PK
        INT part_number PK
    }
```

`recordings` không có khóa ngoại tới `meeting_contexts`: file nhập có trước cuộc họp, `meeting_contexts` của cuộc họp `IMPORT` được tạo khi nhận `meeting.ended`.

## Bảng

| Bảng | Nội dung | Ghi chú |
|---|---|---|
| `ai_settings` | Cấu hình LLM, STT, prompt, thời gian lưu audio | Một dòng `global` |
| `prompt_templates` | Prompt theo phiên bản | Seed `summary-v1`, `extraction-v1`, `qa-v1` trong migration |
| `meeting_contexts` | Bản chụp cuộc họp và mốc xóa, gồm cả participants và bookmarks từ meeting.ended (migration 0003_summary) | Tạo từ `meeting.started`; cuộc họp nhập tạo từ `meeting.ended` |
| `audio_streams` | Kết nối `/ws/audio` của từng máy | Mỗi người tối đa một luồng mở |
| `audio_state_boundaries` | Mốc tạm dừng, tiếp tục và kết thúc để lọc khung gửi lại | Khóa theo cuộc họp và phiên bản. Có thể nhận sự kiện trước `meeting.started` |
| `audio_chunks` | Khúc audio trên MinIO | `transcribed = FALSE` là phần chờ phiên âm bù |
| `recordings` | File nhập, gồm cả phiên tải lên | Trạng thái bên dưới |
| `recording_upload_parts` | Phần đã nhận của multipart upload | `receivedParts` trong `Upload` |
| `speaker_labels` | Nhãn người nói và người được gán | Gán nhãn cập nhật mọi đoạn mang nhãn đó trong một transaction |
| `transcript_segments` | Đoạn phiên âm | Có FULLTEXT `ngram` cho tìm kiếm tiếng Việt |
| `transcript_segment_edits` | Lịch sử sửa đoạn | Chỉ thêm |
| `processing_jobs` | Job AI sau họp | Một job mỗi cuộc họp |
| `ai_results` | Kết quả LLM đã kiểm schema | Một dòng mỗi loại và `generation` |
| `qa_usage` | Số câu hỏi đáp mỗi người mỗi cuộc họp mỗi ngày | Không lưu câu hỏi, câu trả lời (V15) |
| `admin_audit_logs` | Nhật ký đổi cấu hình AI | BR-ADM-03 |
| `outbox_events` | `transcript.segment-finalized`, `processing.progressed`, `summary.generated`, `actionitems.extracted`, `processing.failed` | Gửi bằng aiokafka sau commit |
| `processed_events` | Dedup `meeting.started`, `meeting.paused`, `meeting.resumed`, `participant.left`, `meeting.ended` | |

Trạng thái `recordings.status` gộp `Upload.status` và `Recording.status` của OpenAPI:

| Trạng thái | `Upload.status` | `Recording.status` | Khi |
|---|---|---|---|
| `UPLOADING` | `UPLOADING` | | Đang nhận phần |
| `PROCESSING` | `PROCESSING` | | Đã ghép file, đang đo thời lượng và kiểm định dạng |
| `READY` | `READY` | `READY` | Kiểm xong, chờ tạo cuộc họp |
| `USED` | `READY` | `USED` | meeting-service đã tạo cuộc họp `IMPORT` |
| `FAILED` | `FAILED` | | Sai định dạng, quá 4 giờ (V08), hết 24 giờ chưa tải xong |

## Quy tắc ghi

| Tình huống | Cách ghi |
|---|---|
| Nhận khung audio | Bỏ khung có `seq <= last_acked_seq`. Ghép khung thành khúc, lưu MinIO, thêm `audio_chunks`, rồi mới cập nhật `last_acked_seq` và gửi `ack` |
| Chốt đoạn (`PER_DEVICE`) | So với đoạn của người khác chồng thời gian; trùng thì đoạn độ tin cậy thấp hơn sang `DUPLICATE` với `duplicate_of_id`. Đoạn `FINAL` mới ghi outbox `transcript.segment-finalized` |
| Tìm kiếm | Kiểm quyền trước khi truy vấn. Trong nhóm, giới hạn theo `team_id` và ID từ `/internal/meetings/viewable`. Chỉ tìm đoạn `FINAL` còn hạn của cuộc họp `ENDED`. Dùng `MATCH(text) AGAINST (? IN BOOLEAN MODE)` và bổ sung `LIKE` theo `utf8mb4_0900_ai_ci` cho từ ngắn, dấu câu và từ bị bỏ qua. Kiểm lại cụm từ và vị trí trên văn bản gốc, kể cả dấu tổ hợp. |
| Worker nhận job | `SELECT ... WHERE status IN (...) AND next_attempt_at <= now AND (locked_until IS NULL OR locked_until < now) FOR UPDATE SKIP LOCKED`, đặt `locked_by`, `locked_until` |
| Đổi bước job | Tăng `sequence`, ghi outbox `processing.progressed` cùng transaction |
| Tạo lại (`/internal/meetings/{id}/reprocess`) | Tăng `generation`, `reprocess_count`; đặt `reextract_tasks` và về `PENDING`. Worker chuyển thẳng sang `SUMMARIZING` để giữ các đoạn đã sửa. Chỉ chạy `EXTRACTING` khi được yêu cầu |
| Hạn mức hỏi đáp | Một câu lệnh, xem bên dưới bảng. Số dòng bị ảnh hưởng bằng 0 thì trả `RATE_LIMITED`. Chi tiết ở [docs/ai/qa.md](../../ai/qa.md) |
| Dọn audio | Hạn bằng `ended_at` cộng số ngày lưu. Ở mức 0, `audio_expires_at` để trống đến khi job `COMPLETED`. Khi đổi cấu hình, tính lại cho cuộc họp `ENDED` còn hạn. Sau khi xóa object MinIO thành công, xóa `audio_chunks` và đặt `audio_purged_at` trong cùng transaction. Giữ dòng `recordings` đã dùng và nội dung phiên âm. |
| Dọn phiên âm | Khi `transcript_expires_at` tới: xóa `transcript_segments` (kéo theo lịch sử sửa), `speaker_labels`, `ai_results`, `qa_usage`; đặt `transcript_purged_at`. Giữ `meeting_contexts` và `processing_jobs` cho thống kê |

Câu lệnh tăng hạn mức hỏi đáp. MySQL gán từ trái sang phải, nên `updated_at` phải đứng trước `question_count`; đặt ngược thì `updated_at` so với giá trị đã tăng. Khi đã đủ 20, không cột nào đổi và số dòng bị ảnh hưởng là 0 (đã chạy thử trên MySQL 8.0):

```sql
INSERT INTO qa_usage (meeting_id, user_id, usage_date, question_count, updated_at)
VALUES (?, ?, ?, 1, ?)
ON DUPLICATE KEY UPDATE
  updated_at = IF(question_count < 20, VALUES(updated_at), updated_at),
  question_count = IF(question_count < 20, question_count + 1, question_count);
```

FULLTEXT `ngram` dùng `ngram_token_size` mặc định 2 của MySQL. Tìm kiếm tiếng Việt có dấu cần đo lại khi có dữ liệu thật; nếu kết quả kém, tách tìm kiếm sang công cụ riêng là quyết định cần ghi vào decision log.

## Ánh xạ

| Nguồn | Bảng |
|---|---|
| `Segment`, `SegmentSlice` | `transcript_segments` có `status = 'FINAL'`, tên người nói từ `speaker_labels` và `audio_streams.display_name`; `audioAvailable` là `audio_purged_at IS NULL` |
| `SpeakerLabel` | `speaker_labels`, đếm đoạn theo `idx_transcript_segments_label` |
| `ProcessingJob` | `processing_jobs` |
| `Answer` | Không lưu; `remainingToday` là 20 trừ `qa_usage.question_count` |
| `Upload`, `Recording` | `recordings`, `recording_upload_parts` |
| `AiSettings`, `LlmModeAvailability` | `ai_settings` |
| `AiStats` | `processing_jobs` theo `idx_processing_jobs_stats`, tổng thời lượng từ `meeting_contexts` |

### Hạn audio theo điều khoản

Alembic 0005 thêm `meeting_contexts.audio_retention_days` nhận từ `meeting.ended`. Giá trị 0 yêu cầu xóa khi job hoàn tất. NULL chỉ sự kiện cũ hoặc file nhập. Khởi động lại không được tính lại hạn đã chốt.
