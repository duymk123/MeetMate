# meetmate_focus

Schema: [init.sql](init.sql). Use case: [07-focus.md](../../use-cases/07-focus.md), UC-ADM-03, UC-ADM-04. API: [focus-service-openapi.yaml](../../api/focus-service-openapi.yaml).

```mermaid
erDiagram
    meeting_focus_policies ||--o{ focus_sessions : has
    focus_sessions ||--o{ focus_self_pauses : has
    focus_sessions ||--o{ focus_warnings : raises
    focus_warnings ||--o| warning_disputes : has
    meeting_focus_policies ||--o| focus_reports : has
    focus_reports ||--o{ focus_participant_reports : has
    meeting_focus_policies {
        CHAR36 meeting_id PK
        CHAR36 host_id
        VARCHAR level
        JSON thresholds
        JSON enabled_signals
    }
    focus_sessions {
        CHAR36 id PK
        CHAR36 meeting_id FK
        CHAR36 user_id
        VARCHAR status
    }
    focus_self_pauses {
        CHAR36 id PK
        CHAR36 session_id FK
        VARCHAR kind
    }
    focus_warnings {
        CHAR36 id PK
        CHAR36 session_id FK
        CHAR36 client_event_id
        VARCHAR signal_type
        VARCHAR catalog_item_key
        VARCHAR status
    }
    warning_disputes {
        CHAR36 warning_id PK
        VARCHAR reason
        VARCHAR decision
    }
    focus_reports {
        CHAR36 meeting_id PK
        DATETIME dispute_deadline
        DATETIME review_deadline
        JSON anonymous_summary
    }
    focus_participant_reports {
        CHAR36 id PK
        CHAR36 meeting_id FK
        CHAR36 user_id
        DECIMAL focus_ratio
    }
    focus_settings {
        VARCHAR config_key PK
        JSON levels
        INT catalog_version
    }
    app_catalog_items {
        VARCHAR item_key PK
        VARCHAR category
        BOOLEAN active
    }
```

`focus_warnings.catalog_item_key` trỏ tới `app_catalog_items.item_key` nhưng không có khóa ngoại: mục danh mục chỉ bị tắt (`active = FALSE`), không bị xóa.

## Bảng

| Bảng | Nội dung | Ghi chú |
|---|---|---|
| `focus_settings` | Ngưỡng theo mức, thời hạn giải trình | Một dòng `global`, seed trong migration với V14 cho `MEDIUM` |
| `app_catalog_items` | Danh mục ứng dụng | Seed các mục nhóm `MEETING` với `is_system = TRUE` |
| `meeting_focus_policies` | Chính sách đã khóa của cuộc họp | Tạo khi nhận `meeting.started`; cuộc họp tắt giám sát vẫn có dòng với `enabled = FALSE` để từ chối mở phiên. `meeting_pauses` chép `pauses` của `meeting.ended` để tính lại báo cáo khi bỏ cảnh báo |
| `focus_sessions` | Phiên giám sát từng người | `monitored_seconds` cộng dồn khi phiên rời `ACTIVE`, chưa trừ thời gian cuộc họp `PAUSED` |
| `focus_self_pauses` | Khoảng phiên không được giám sát | `kind = SELF`: tự tạm dừng, mỗi phiên tối đa một khoảng mở, cộng vào `self_paused_seconds`. `kind = ABSENT`: rời phòng rồi vào lại, luôn có `resumed_at`, không tính là tự tạm dừng |
| `focus_warnings` | Cảnh báo | `duration_sec` là generated column. `auto_ended = TRUE`: `ended_at` do server đặt lúc đóng phiên, máy người dùng còn được báo lại mốc sớm hơn |
| `warning_disputes` | Giải trình và quyết định | Một giải trình mỗi cảnh báo |
| `focus_reports` | Báo cáo cuộc họp | Giữ lại sau khi xóa dữ liệu từng người |
| `focus_participant_reports` | Số liệu từng người | Xóa theo `focus_reports.review_deadline` |
| `admin_audit_logs` | Nhật ký đổi cấu hình, danh mục | BR-ADM-03 |
| `outbox_events` | `focus.live-status`, `focus.report-ready`, `focus.warning-disputed`, `focus.dispute-resolved` | |
| `processed_events` | Dedup `meeting.started`, `participant.left`, `meeting.ended` | |

## Quy tắc ghi

| Tình huống | Cách ghi |
|---|---|
| Mọi thao tác đổi phiên | Khóa dòng `meeting_focus_policies` của cuộc họp (`FOR UPDATE`) rồi mới đọc phiên, transaction `READ COMMITTED`. Không gọi meeting-service khi đang giữ khóa |
| Mở phiên | Kiểm `meeting_focus_policies.enabled` và `meeting_status <> 'ENDED'`. Đã có phiên của người này thì mở lại (`CLOSED` sang `ACTIVE`) và thêm dòng `focus_self_pauses` `ABSENT` từ `closed_at` cũ tới lúc mở lại. `opened_at` giữ lần mở đầu |
| Mốc `at` do desktop gửi | Kéo về khoảng từ lần đổi trạng thái gần nhất tới giờ server, để đồng hồ máy lệch không tạo khoảng âm hoặc chồng nhau |
| Nhận cảnh báo | Khóa dòng `meeting_focus_policies` như thao tác phiên. `INSERT` với `uk_focus_warnings_client_event`; trùng thì trả cảnh báo đã có (200 thay vì 201), lần gửi lại có `endedAt` thì ghi như `PATCH` |
| Cảnh báo gửi muộn | Tới 5 phút sau `meeting_ended_at`, phiên đã `CLOSED` vẫn nhận nếu `startedAt` nằm trong khoảng `LIVE` và trước lúc đóng phiên. Không có `endedAt` thì lấy `closed_at`. Tính lại dòng `focus_participant_reports` của người đó, không phát lại `focus.report-ready` |
| Kết thúc cảnh báo | Đặt `ended_at` một lần. Cảnh báo `auto_ended` được đổi sang mốc sớm hơn một lần, trong lúc họp hoặc tới 5 phút sau khi họp kết thúc, rồi `auto_ended = FALSE` và tính lại báo cáo |
| Số liệu trực tiếp | Đếm `focus_sessions` `ACTIVE` và người có cảnh báo `ended_at IS NULL`; tăng `live_sequence` trong cùng transaction rồi ghi outbox |
| `meeting.started` | Thêm `meeting_focus_policies`; đã có dòng (do `meeting.ended` đến trước) thì bỏ qua |
| `participant.left`, `meeting.ended` | Đóng phiên, đóng khoảng tự tạm dừng, đặt `ended_at` và `auto_ended = TRUE` cho cảnh báo còn mở bằng thời điểm của message. `meeting.ended` ghi thêm `meeting_ended_at` và `meeting_pauses`; chưa có dòng chính sách thì tạo luôn ở `ENDED`. `participant.left` có `occurredAt` sớm hơn `last_activated_at` là của lần vào trước, bỏ qua |
| Tạo báo cáo | Cùng transaction với xử lý `meeting.ended`, chỉ khi `enabled = TRUE`: tính `focus_participant_reports` từ phiên, khoảng tự tạm dừng, cảnh báo và `pauses` của message (trừ thời gian cuộc họp `PAUSED`), ghi `focus_reports`, ghi outbox `focus.report-ready`. Công thức ở [focus-engine.md](../../architecture/focus-engine.md#tỉ-lệ-tập-trung) |
| Chủ trì bỏ cảnh báo (`DISMISS`) | Khóa rồi tính lại dòng `focus_participant_reports` của người đó trong cùng transaction với `warning_disputes`. Transaction dùng `READ COMMITTED`: bỏ hai cảnh báo của một người cùng lúc thì lần sau phải thấy kết quả lần trước |
| Giải trình khi chưa có dòng `focus_reports` | Từ chối với `INVALID_STATE`: hạn giải trình tính từ khi có báo cáo |
| Hết `dispute_deadline` | Từ chối giải trình mới (`DISPUTE_WINDOW_CLOSED`) bằng cách so thời gian, không cần job |
| Hết `review_deadline`, job chưa chạy | Vẫn cho xem. Xử lý giải trình trả `DISPUTE_REVIEW_CLOSED`. Chỉ trả `FOCUS_REPORT_EXPIRED` khi `purged_at` có giá trị |
| Admin sửa ngưỡng, hạn giải trình (UC-ADM-03, UC-ADM-04) | Khóa dòng `focus_settings` (`FOR UPDATE`), so `version`, ghi `admin_audit_logs` `SETTINGS_UPDATED` trong cùng transaction. Entity không ánh xạ `catalog_version`, để lưu ngưỡng không ghi đè lần tăng phiên bản danh mục và sửa danh mục không đổi `version` của cấu hình. Gửi y nguyên thì không ghi gì |
| Admin thêm, sửa, xóa mục danh mục (UC-ADM-03) | Khóa dòng `focus_settings` `global` trước (`SELECT ... FOR UPDATE`) để hai lần sửa cùng lúc không cùng thêm một tên tiến trình vào hai mục. Ghi `app_catalog_items`, tăng `catalog_version` bằng `catalog_version + 1`, ghi `admin_audit_logs` `CATALOG_ITEM_*`, cùng transaction. Xóa đặt `active = FALSE`; thêm lại khóa đã xóa thì bật lại dòng đó. Khóa sai dạng trả 404 trước khi tìm, vì collation không phân biệt hoa thường |
| `admin_audit_logs.details` | `{"before": .., "after": ..}` chỉ gồm phần đã đổi; ngưỡng ghi theo `levels.MỨC.TÍN_HIỆU`. Thêm mục không có `before`, xóa mục không có `after` |
| Hết `review_deadline` | Job tính `anonymous_summary` (bỏ cảnh báo `DISMISSED` và `DISPUTED` chưa xử lý), xóa cứng `focus_participant_reports`, `focus_self_pauses`, rồi `focus_sessions` (kéo theo cảnh báo và giải trình), đặt `purged_at` |

## Ánh xạ

| Nguồn | Bảng |
|---|---|
| `FocusSessionBundle` | `focus_sessions`, `meeting_focus_policies`, `focus_settings.catalog_version` |
| `Warning`, `Dispute` | `focus_warnings`, `warning_disputes`, tên mục từ `app_catalog_items` |
| `MeetingFocusReport`, `ParticipantReport` | `focus_reports`, `focus_participant_reports`; `pendingDisputes` đếm `warning_disputes` chưa có `decision` |
| `AnonymousSummary` | `focus_reports.anonymous_summary` |
| `AppCatalog`, `CatalogItem` | `app_catalog_items` có `active = TRUE`, `focus_settings.catalog_version` |
| `FocusSettings` | `focus_settings` |
