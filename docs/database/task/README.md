# meetmate_task

Schema: [init.sql](init.sql). Use case: [06-task.md](../../use-cases/06-task.md). API: [task-service-openapi.yaml](../../api/task-service-openapi.yaml).

```mermaid
erDiagram
    tasks ||--o| task_sources : "AI trích xuất"
    tasks ||--o{ task_history : has
    tasks {
        CHAR36 id PK
        CHAR36 team_id
        VARCHAR status
        CHAR36 assignee_id
        DATETIME due_at
        VARCHAR origin
        CHAR36 meeting_id
        INT ai_generation
        VARCHAR ai_item_key
    }
    task_sources {
        CHAR36 task_id PK
        JSON segment_ids
        VARCHAR quote
        DECIMAL confidence
    }
    task_history {
        CHAR36 id PK
        CHAR36 task_id FK
        VARCHAR kind
        VARCHAR field
    }
```

## Bảng

| Bảng | Nội dung | Ghi chú |
|---|---|---|
| `tasks` | Công việc | Thông tin cuộc họp nguồn và tên nhóm được chụp lúc tạo, không tra lại |
| `task_sources` | Bằng chứng từ phiên âm | Một dòng mỗi việc AI trích xuất |
| `task_history` | Lịch sử và ghi chú | Mỗi trường đổi một dòng `FIELD_CHANGED` |
| `outbox_events` | `tasks.suggested`, `tasks.unassigned`, `task.assigned`, `task.status-changed`, `task.due-soon`, `task.overdue` | |
| `processed_events` | Dedup `actionitems.extracted`, `team.member-removed` | |

## Quy tắc ghi

| Tình huống | Cách ghi |
|---|---|
| Nhận `actionitems.extracted` | Một transaction: dedup, nếu `replaceSuggested` thì xóa cứng việc `SUGGESTED` của cuộc họp, thêm việc mới và `task_sources`, ghi outbox `tasks.suggested`. Việc `SUGGESTED` chưa ai duyệt nên xóa cứng không mất dữ liệu nghiệp vụ |
| Chuyển trạng thái | `UPDATE ... WHERE id = ? AND status = ? AND version = ?`, thêm `task_history`, ghi outbox `task.status-changed` |
| Đổi `due_at` | Đặt lại `due_soon_notified_at`, `overdue_notified_at` về NULL (UC-TASK-04 bước 3) |
| Scheduler nhắc hạn | Chọn việc `OPEN`, `IN_PROGRESS` có `due_at` trong 24 giờ tới và `due_soon_notified_at IS NULL`, khóa từng dòng bằng `FOR UPDATE SKIP LOCKED` |
| Nhận `team.member-removed` | Bỏ `assignee_id` của việc `OPEN`, `IN_PROGRESS`, thêm `task_history` với `changed_by` NULL, ghi `task.assigned` cho từng việc và một `tasks.unassigned` |

Luật `OPEN` không sang thẳng `DONE` (BR-TASK-05) nằm ở code, vì CHECK của MySQL không so được giá trị cũ và mới.

## Ánh xạ

| Nguồn | Bảng |
|---|---|
| `TaskSummary`, `TaskDetail` | `tasks`; `overdue` tính lúc đọc từ `due_at` và `status`; tên người lấy từ auth-service |
| `TaskSource` | `task_sources`, cộng `meeting_title`, `meeting_started_at` của `tasks` |
| `TaskHistoryEntry` | `task_history` |
| `/internal/tasks?meetingId=` | `tasks` theo `idx_tasks_meeting`, meeting-service lấy bảng việc để xuất biên bản, ai-service lấy tiêu đề và trạng thái của việc đã xử lý cho lần trích xuất lại |
