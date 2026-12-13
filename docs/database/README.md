# Database MeetMate

Mỗi service có một database MySQL 8 riêng (P1). Mỗi thư mục con gồm `init.sql` (schema tham chiếu, dùng làm `V1__init.sql` của Flyway) và `README.md` (ERD, ràng buộc, thời gian lưu, ánh xạ với OpenAPI và Kafka). Mô tả cột viết bằng comment ngay trong `init.sql`.

| Phiên bản | Ngày | Trạng thái |
|---|---|---|
| 0.1 | 2026-12-13 | Bản nháp, theo đặc tả use case 0.2, OpenAPI 0.1, Kafka contract 0.1 |

## Danh sách database

| Service | Database | Cổng dev | Thư mục | Số bảng |
|---|---|---|---|---|
| auth-service | `meetmate_auth` | 33101 | [auth/](auth/README.md) | 4 |
| team-service | `meetmate_team` | 33102 | [team/](team/README.md) | 8 |
| meeting-service | `meetmate_meeting` | 33103 | [meeting/](meeting/README.md) | 10 |
| task-service | `meetmate_task` | 33104 | [task/](task/README.md) | 5 |
| focus-service | `meetmate_focus` | 33105 | [focus/](focus/README.md) | 12 |
| notification-service | `meetmate_notification` | 33106 | [notification/](notification/README.md) | 6 |
| ai-service | `meetmate_ai` | 33107 | [ai/](ai/README.md) | 16 |

api-gateway không có database. Keycloak có database riêng do Keycloak quản lý, không nằm trong tài liệu này.

## Quy ước chung

Theo mục 10 COMMON-ARCHITECTURE, cụ thể cho MeetMate:

| Mục | Quy ước |
|---|---|
| ID | `CHAR(36)` UUID, sinh ở service. Không dùng `AUTO_INCREMENT`. Ngoại lệ: bảng cấu hình chỉ có một dòng dùng khóa `config_key VARCHAR(30)` giá trị `global` |
| userId | Bằng `sub` của Keycloak. `user_profiles.id` của auth-service cũng là `sub` |
| Thời gian | `DATETIME(6)` lưu UTC. JDBC `serverTimezone=UTC`, `hibernate.jdbc.time_zone: UTC`. Mốc trong cuộc họp là `BIGINT` mili giây từ `started_at`, tên cột kết thúc bằng `_ms` |
| Ngày theo lịch | `DATE`, tính theo múi giờ nhóm (ví dụ hạn mức hỏi đáp V15 tính theo ngày) |
| Enum | `VARCHAR(n)` cộng `CHECK (... IN (...))`, không dùng kiểu `ENUM` của MySQL |
| Boolean | `BOOLEAN` (MySQL lưu `TINYINT(1)`) |
| JSON | Cột `JSON` cho dữ liệu có cấu trúc mà service không query theo trường con: nội dung biên bản, danh sách id, ngưỡng, payload outbox |
| Khóa lạc quan | Bảng có trường `version` trong OpenAPI có cột `version BIGINT NOT NULL DEFAULT 0`, JPA `@Version` |
| Audit thời gian | `created_at`, `updated_at` do Hibernate đặt (`BaseEntity`). Bảng chỉ thêm, không sửa thì chỉ có `created_at` |
| Tham chiếu sang service khác | UUID mềm, không có khóa ngoại. Tên cột ghi rõ đối tượng: `team_id`, `meeting_id`, `host_id`, `assignee_id` |
| Khóa ngoại | Chỉ trong cùng database. Bảng con bị xóa theo cha khi dọn dữ liệu hết hạn thì dùng `ON DELETE CASCADE` |
| Unique có điều kiện | MySQL không có partial index, nên dùng generated column `STORED` cộng `UNIQUE`, ví dụ mỗi nhóm đúng một `OWNER`. Khóa ngoại trên cột gốc của generated column không được dùng `CASCADE` (lỗi 1215), nên bảng đó được xóa bằng code trước bảng cha |
| Idempotency | `POST` nhận `Idempotency-Key` lưu `idempotency_key VARCHAR(100)` và `request_hash CHAR(64)` (SHA-256 của body) ngay trên bảng tài nguyên, `UNIQUE (<người tạo>, idempotency_key)` |
| Đặt tên | Bảng snake_case số nhiều. Index `idx_<bảng>_<cột>`, unique `uk_<bảng>_<ý nghĩa>` |
| Charset | `utf8mb4`, collation mặc định của MySQL 8 (`utf8mb4_0900_ai_ci`, không phân biệt hoa thường và dấu khi so sánh). Vì vậy CHECK về chữ hoa, chữ thường phải ghi rõ: `email = LOWER(email) COLLATE utf8mb4_bin`, `REGEXP_LIKE(code, ..., 'c')` |

### Bảng outbox và dedup

Service phát Kafka có `outbox_events`; service nhận Kafka có `processed_events`. Hai bảng giống nhau ở mọi service:

```sql
CREATE TABLE outbox_events (
  id CHAR(36) PRIMARY KEY,                 -- = messageId
  aggregate_id CHAR(36) NOT NULL,          -- = Kafka key
  event_type VARCHAR(100) NOT NULL,        -- = topic
  payload JSON NOT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
  created_at DATETIME(6) NOT NULL,
  published_at DATETIME(6) NULL,
  CHECK (status IN ('PENDING','PUBLISHED')),
  INDEX idx_outbox_events_pending (status, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE processed_events (
  id CHAR(36) PRIMARY KEY,                 -- = messageId của message nguồn
  event_type VARCHAR(100) NOT NULL,
  processed_at DATETIME(6) NOT NULL,
  INDEX idx_processed_events_time (processed_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
```

| Service | `outbox_events` | `processed_events` |
|---|---|---|
| auth | Có | Không |
| team | Có | Không |
| meeting | Có | Có |
| task | Có | Có |
| focus | Có | Có |
| notification | Không | Có |
| ai | Có | Có |

Job dọn dẹp xóa `outbox_events` đã `PUBLISHED` quá 7 ngày và `processed_events` quá 14 ngày (lâu hơn retention 7 ngày của topic, nên message phát lại vẫn bị dedup).

## Thời gian lưu và dọn dữ liệu

Theo C07, C13 và V16. Mỗi service tự dọn dữ liệu của mình bằng scheduler.

| Dữ liệu | Service | Khi nào xóa | Cách xóa |
|---|---|---|---|
| Khúc audio trên MinIO và `audio_chunks` | ai | Sau `audio_retention_days` (mặc định 7, 0 là ngay khi job `COMPLETED`) | Lifecycle rule của MinIO xóa object; scheduler xóa dòng và đặt `meeting_contexts.audio_purged_at` |
| Đoạn phiên âm, lịch sử sửa, nhãn người nói | ai | Sau `transcript_retention_days` đã chụp vào cuộc họp | Xóa dòng, đặt `meeting_contexts.transcript_purged_at` |
| Kết quả AI thô | ai | Cùng lúc với phiên âm | Xóa dòng |
| File nhập chưa tải xong | ai | 24 giờ sau khi mở phiên tải | Hủy multipart upload, đặt `FAILED` |
| Biên bản và các phiên bản | meeting | Sau `minutes_retention_days` nếu nhóm chọn (mặc định không xóa) | Xóa `minutes_versions`, đặt `minutes.purged_at` |
| Cảnh báo, giải trình, báo cáo từng người | focus | Sau `review_deadline` | Xóa dòng, giữ `focus_reports.anonymous_summary`, đặt `purged_at` |
| Thông báo trong app | notification | 90 ngày (V16) | Xóa dòng theo `expires_at` |
| OTP | auth | 1 ngày sau khi hết hạn | Xóa dòng |

Trích đoạn nguyên văn trong `task_sources` không bị xóa theo phiên âm (UC-TRANS-02 E3).

## Kiểm tra

Mỗi `init.sql` đã được chạy thử trên MySQL 8.0 vào database trống. Để chạy lại:

```powershell
docker compose up -d mysql-auth
```

```powershell
Get-Content docs/database/auth/init.sql | docker compose exec -T mysql-auth mysql -uroot -p meetmate_auth
```
