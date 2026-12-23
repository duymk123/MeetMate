# meetmate_meeting

Schema: [init.sql](init.sql). Use case: [03-meeting.md](../../use-cases/03-meeting.md), [05-minutes.md](../../use-cases/05-minutes.md). API: [meeting-service-openapi.yaml](../../api/meeting-service-openapi.yaml).

```mermaid
erDiagram
    meetings ||--o{ agenda_items : has
    meetings ||--o{ meeting_participants : invites
    meetings ||--o{ meeting_consents : records
    meetings ||--o{ meeting_pauses : has
    meetings ||--o{ meeting_bookmarks : has
    meetings ||--o| minutes : has
    minutes ||--o{ minutes_versions : has
    meetings {
        CHAR36 id PK
        CHAR36 team_id
        CHAR36 host_id
        VARCHAR status
        VARCHAR capture_mode
        VARCHAR call_mode
        INT terms_version
        VARCHAR llm_mode
        VARCHAR processing_status
    }
    meeting_participants {
        CHAR36 id PK
        CHAR36 meeting_id FK
        CHAR36 user_id
        VARCHAR role
        VARCHAR status
        DATETIME last_heartbeat_at
    }
    meeting_consents {
        CHAR36 id PK
        CHAR36 meeting_id FK
        CHAR36 user_id
        INT terms_version
    }
    meeting_pauses {
        CHAR36 id PK
        CHAR36 meeting_id FK
        BIGINT paused_at_ms
        BIGINT resumed_at_ms
    }
    meeting_bookmarks {
        CHAR36 id PK
        CHAR36 meeting_id FK
        BIGINT offset_ms
    }
    agenda_items {
        CHAR36 id PK
        CHAR36 meeting_id FK
        INT position
    }
    minutes {
        CHAR36 id PK
        CHAR36 meeting_id FK
        VARCHAR status
        INT latest_version_number
        INT published_version_number
    }
    minutes_versions {
        CHAR36 id PK
        CHAR36 minutes_id FK
        INT version_number
        VARCHAR source
        JSON content
    }
```

## Bảng

| Bảng | Nội dung | Ghi chú |
|---|---|---|
| `meetings` | Cuộc họp và giá trị chụp từ nhóm | Chuyển trạng thái bằng `UPDATE ... WHERE id = ? AND status = ?` (cập nhật có điều kiện), kiểm số dòng bị ảnh hưởng |
| `agenda_items` | Chương trình họp | Sửa cuộc họp: xóa hết rồi thêm lại |
| `meeting_participants` | Người được mời và trạng thái trong phòng | Không xóa dòng; bỏ người là chuyển `REMOVED` |
| `meeting_consents` | Đồng ý điều khoản | Đồng ý hợp lệ khi `terms_version` bằng `meetings.terms_version` |
| `meeting_pauses` | Mốc tạm dừng, tiếp tục | Đúng một khoảng đang mở mỗi cuộc họp |
| `meeting_bookmarks` | Đánh dấu thời điểm | Xóa cứng được khi cuộc họp chưa kết thúc (UC-MEET-08) |
| `minutes` | Trạng thái biên bản | Một dòng mỗi cuộc họp `ENDED` |
| `minutes_versions` | Nội dung từng phiên bản | Chỉ thêm |
| `outbox_events` | 10 topic của meeting-service | |
| `processed_events` | Dedup `team.member-removed`, `processing.progressed`, `summary.generated`, `processing.failed` | |

## Ràng buộc đáng chú ý

| Ràng buộc | Mục đích |
|---|---|
| `uk_meeting_participants_host` | Mỗi cuộc họp đúng một chủ trì (BR-MEET-01) |
| `CHECK` IMPORT có `recording_id`, xác nhận đồng ý, tắt giám sát | UC-MEET-10 |
| `uk_meetings_recording` | Một file nhập chỉ tạo được một cuộc họp |
| `CHECK (camera_enabled = FALSE OR focus_enabled = TRUE)` | Camera chỉ dùng cho giám sát |
| `chk_meetings_call_capture`, `chk_meetings_call_url` | Họp trong MeetMate luôn `PER_DEVICE` và không có link ngoài (BR-MEET-09) |
| `uk_meeting_pauses_open` | Không tạm dừng hai lần liên tiếp |
| `uk_minutes_versions_generation` | `summary.generated` gửi lặp không tạo hai phiên bản |
| `CHECK (published_version_number <= latest_version_number)` | Phiên bản phát hành phải có thật |
| `CHECK (reprocess_count BETWEEN 0 AND 5)` | V11. Giá trị nằm cả ở cấu hình; đổi V11 thì cần migration sửa CHECK |
| `CHECK (end_reason ...)` có `HOST_REMOVED` | Chủ trì rời nhóm khi cuộc họp đang diễn ra (NEN-MEET-01). `init.sql` đã ghi giá trị mới; database tạo từ V1 được `V2__end_reason_host_removed.sql` thay CHECK cũ bằng `chk_meetings_end_reason` |

## Quy tắc đọc

| Câu hỏi | Truy vấn |
|---|---|
| Người dùng xem được cuộc họp không | Có dòng `meeting_participants` với `status <> 'REMOVED'` |
| Đồng ý còn hiệu lực không | `meeting_consents` có `terms_version = meetings.terms_version` |
| Người không được mời xem biên bản | `minutes.published_version_number` không NULL và người đó là thành viên nhóm (hỏi team-service) |
| Tab "Đã kết thúc" của SCR-06 | `meetings` của nhóm có `status = 'ENDED'`, ghép với `minutes.published_version_number` |

## Ánh xạ

| Nguồn | Bảng |
|---|---|
| `MeetingDetail`, `MeetingSummary` | `meetings`, `agenda_items`, `meeting_participants`, `meeting_pauses`, `minutes` |
| `MeetingTerms`, `Consent` | `meetings` (sinh nội dung), `meeting_consents` |
| `Bookmark` | `meeting_bookmarks` |
| `MinutesView`, `MinutesVersion` | `minutes`, `minutes_versions` |
| `meeting.ended` (Kafka) | Đọc `meetings`, `agenda_items`, `meeting_participants`, `meeting_bookmarks`, `meeting_pauses` trong transaction kết thúc |

### Hạn audio theo điều khoản

Flyway V3 thêm `meetings.audio_retention_days` cho hạn audio lúc đọc điều khoản. Khi bắt đầu, khóa giá trị này và gửi lại qua `meeting.ended`. NULL dành cho bản ghi cũ hoặc cuộc họp chưa đồng bộ.

### Trạng thái mic, camera trong phòng

Flyway V4 thêm `meeting_participants.mic_on`, `camera_on` cho danh sách "Trong phòng" (UC-MEET-05 A6). Hai cột chỉ có nghĩa khi `status = 'JOINED'`; ghi không tăng `version`, như `last_heartbeat_at`. V4 cũng tăng `terms_version` của cuộc họp `SCHEDULED` có dùng camera vì điều khoản thêm một câu, nên mọi người đồng ý lại.

### Gọi video trong MeetMate

Flyway V5 thêm `meetings.call_mode` (C18). Cuộc họp đã có là `EXTERNAL` nên điều khoản và đồng ý của chúng không đổi. Vé LiveKit không lưu vào database.
