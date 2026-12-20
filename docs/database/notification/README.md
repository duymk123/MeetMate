# meetmate_notification

Schema: [init.sql](init.sql). Use case: [08-notification.md](../../use-cases/08-notification.md). API: [notification-service-openapi.yaml](../../api/notification-service-openapi.yaml).

```mermaid
erDiagram
    notifications ||--o{ email_deliveries : "gửi email"
    user_directory {
        CHAR36 user_id PK
        VARCHAR email
        VARCHAR display_name
    }
    notifications {
        CHAR36 id PK
        CHAR36 user_id
        VARCHAR type
        CHAR36 source_message_id
        DATETIME read_at
        DATETIME expires_at
    }
    notification_preferences {
        CHAR36 user_id PK
        VARCHAR type PK
        BOOLEAN email_enabled
        BOOLEAN os_notification_enabled
    }
    email_deliveries {
        CHAR36 id PK
        CHAR36 notification_id FK
        VARCHAR to_email
        VARCHAR status
        INT attempts
    }
    meeting_reminders {
        CHAR36 meeting_id PK
        DATETIME remind_at
        JSON recipient_ids
        VARCHAR status
    }
```

## Bảng

| Bảng | Nội dung | Ghi chú |
|---|---|---|
| `user_directory` | Email, tên để gửi thông báo | Dựng từ `user.registered`; gặp `userId` chưa có thì gọi auth-service rồi lưu |
| `notifications` | Thông báo trong app | 19 loại, khớp `NotificationType`. `link` theo bảng deep link ở [desktop.md](../../architecture/desktop.md#liên-kết-meetmate) |
| `notification_preferences` | Tùy chọn khác mặc định | Không có dòng là dùng mặc định |
| `email_deliveries` | Hàng đợi và trạng thái email | Thử tối đa 5 lần; hết lượt thì `FAILED` |
| `meeting_reminders` | Lịch nhắc 15 phút trước giờ họp | Một dòng mỗi cuộc họp `SCHEDULED` |
| `processed_events` | Dedup mọi topic notification-service nhận | |

Template email nằm trong `resources/templates/email` của service, không lưu trong database. SYSTEM-OVERVIEW mục 10 có ghi bảng `email_templates`; bảng này được bỏ vì nội dung template đi theo phiên bản code.

## Quy tắc ghi

| Tình huống | Cách ghi |
|---|---|
| Nhận message | Một transaction: dedup `processed_events`, thêm `notifications` cho từng người nhận, thêm `email_deliveries` khi loại có email và người nhận bật email. Sau commit mới đẩy STOMP |
| Lời mời nhóm tới email chưa có tài khoản | Chỉ có `email_deliveries` với `user_id` NULL |
| Gửi email | Bộ gửi định kỳ khóa một dòng `PENDING` đến hạn bằng `FOR UPDATE SKIP LOCKED`, gửi rồi đặt `SENT`. Gửi lỗi thì tăng `attempts` và hẹn lại sau 1, 2, 4, 8 phút; lần thứ 5 vẫn lỗi thì `FAILED`. `last_error` chỉ ghi tên lỗi, không ghi địa chỉ hay nội dung email |
| Đánh dấu đã đọc | `UPDATE notifications SET read_at = ? WHERE id = ? AND user_id = ? AND read_at IS NULL` |
| `meeting.scheduled`, `meeting.updated` | Upsert `meeting_reminders` nếu `meetingVersion` lớn hơn; giờ họp đổi thì tính lại `remind_at` và về `PENDING` |
| `meeting.cancelled`, `meeting.started` | `CANCELLED`; cuộc họp bắt đầu sớm thì không nhắc |
| Scheduler nhắc họp | Chọn `PENDING` có `remind_at <= now`, khóa `FOR UPDATE SKIP LOCKED`, tạo thông báo, đặt `SENT`. Quá giờ họp mới chạy tới thì `SKIPPED` |
| Dọn dữ liệu | Xóa `notifications` quá `expires_at` (V16), `email_deliveries` quá 30 ngày, `meeting_reminders` đã xong quá 7 ngày |

## Giờ trong email

Payload `team.member-invited`, `team.member-joined`, `team.member-removed` không có múi giờ của nhóm. Email của ba loại này định dạng giờ theo `Asia/Ho_Chi_Minh` (ví dụ hạn lời mời `09:10 ngày 20/12/2026`) và ghi rõ là giờ Việt Nam. Payload các topic của task-service (`task.assigned`, `task.status-changed`, `tasks.unassigned`) cũng không có múi giờ nhóm, nên hạn việc trong thông báo và email định dạng theo `Asia/Ho_Chi_Minh`, kèm chữ "(giờ Việt Nam)". Payload các topic của focus-service (`focus.report-ready`, `focus.warning-disputed`) cũng vậy: hạn giải trình và hạn xử lý theo giờ Việt Nam. Các loại khác định dạng theo múi giờ nhóm như UC-NOTI-02.

## Ánh xạ

| Nguồn | Bảng |
|---|---|
| `Notification`, `NotificationPage` | `notifications`; `read` là `read_at IS NOT NULL` |
| `/notifications/unread-count` | Đếm theo `idx_notifications_unread` |
| `Preferences` | `notification_preferences` ghép với mặc định |
