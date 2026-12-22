# meetmate_team

Schema: [init.sql](init.sql). Use case: [02-team.md](../../use-cases/02-team.md). API: [team-service-openapi.yaml](../../api/team-service-openapi.yaml).

```mermaid
erDiagram
    teams ||--o{ team_members : has
    teams ||--o{ team_invitations : has
    teams ||--o{ team_invite_codes : has
    teams ||--|| team_settings : has
    teams ||--|| team_focus_policies : has
    teams ||--o{ team_app_exceptions : has
    teams {
        CHAR36 id PK
        VARCHAR name
        VARCHAR timezone
        CHAR36 owner_id
    }
    team_members {
        CHAR36 id PK
        CHAR36 team_id FK
        CHAR36 user_id
        VARCHAR role
    }
    team_invitations {
        CHAR36 id PK
        CHAR36 team_id FK
        VARCHAR email
        VARCHAR status
        DATETIME expires_at
    }
    team_invite_codes {
        CHAR36 id PK
        CHAR36 team_id FK
        CHAR8 code UK
        VARCHAR status
    }
    team_settings {
        CHAR36 team_id PK
        VARCHAR llm_mode
        INT transcript_retention_days
        INT minutes_retention_days
    }
    team_focus_policies {
        CHAR36 team_id PK
        BOOLEAN focus_enabled_by_default
        BOOLEAN camera_allowed
        VARCHAR default_level
    }
    team_app_exceptions {
        CHAR36 id PK
        CHAR36 team_id FK
        VARCHAR catalog_item_key
    }
```

## Bảng

| Bảng | Nội dung | Ghi chú |
|---|---|---|
| `teams` | Nhóm | `owner_id` lặp lại OWNER trong `team_members` để đọc nhanh, đổi cùng transaction khi chuyển quyền |
| `team_members` | Thành viên và vai trò | `role`: `OWNER`, `DEPUTY`, `SECRETARY`, `MEMBER` (C17, Flyway V2 nới CHECK). Xóa thành viên là xóa dòng (dữ liệu nhóm không thuộc người đó); sự kiện `team.member-removed` giữ dấu vết |
| `team_invitations` | Lời mời qua email | `PENDING` quá `expires_at` được job chuyển `EXPIRED`; gửi lại thì về `PENDING` với hạn mới |
| `team_invite_codes` | Mã mời | Tạo mã mới: mã cũ sang `REPLACED`, cùng transaction |
| `team_settings` | Chế độ LLM, thời gian lưu | Tạo cùng nhóm với `llm_mode = EXTERNAL_API` (C04, UC-TEAM-01) |
| `team_focus_policies` | Chính sách giám sát mặc định | Tạo cùng nhóm với giá trị mặc định |
| `team_app_exceptions` | Ngoại lệ ứng dụng | Lưu chính sách là xóa hết rồi thêm lại trong một transaction |
| `outbox_events` | `team.member-invited`, `team.member-joined`, `team.member-removed` | |

## Ràng buộc đáng chú ý

| Ràng buộc | Mục đích |
|---|---|
| `uk_team_members_owner` trên `owner_slot` | Mỗi nhóm đúng một OWNER (BR-TEAM-01) |
| `uk_team_members_member` | Một người không vào nhóm hai lần (`ALREADY_TEAM_MEMBER`) |
| `uk_team_invitations_pending` | Không mời trùng một email đang chờ (`ALREADY_INVITED`) |
| `uk_team_invite_codes_active` | Mỗi nhóm tối đa một mã đang dùng |
| Khóa dòng `teams` khi thêm thành viên | Giới hạn 50 người (V04) đúng khi nhiều người vào cùng lúc. Giới hạn nằm trong cấu hình, không đặt CHECK |

## Ánh xạ

| Nguồn | Bảng |
|---|---|
| `TeamDetail`, `TeamSummary` | `teams`, đếm `team_members` |
| `TeamMember`, `InternalMember` | `team_members`, tên lấy từ auth-service `/internal/users/batch` |
| `Invitation`, `IncomingInvitation` | `team_invitations` |
| `InviteCode` | `team_invite_codes` |
| `TeamSettings` | `team_settings` |
| `TeamFocusPolicy` | `team_focus_policies`, `team_app_exceptions` |
| `MeetingDefaults` | `teams`, `team_settings`, `team_focus_policies`, `team_app_exceptions` |
