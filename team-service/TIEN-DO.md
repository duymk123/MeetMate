# Tiến độ team-service

| Mục | Nội dung |
|---|---|
| Người phụ trách | Minh |
| Nhánh | `dev/minh` |
| Tài liệu | [02-team.md](../docs/use-cases/02-team.md), [team-service-openapi.yaml](../docs/api/team-service-openapi.yaml), [docs/database/team](../docs/database/team), [docs/kafka/events.md](../docs/kafka/events.md), [service-skeleton.md](../docs/architecture/service-skeleton.md) |

File này ghi phần code đã làm của service. Link PR, kết quả review và ngày merge vẫn ghi ở file chia việc trên Google Sheet. Cách cập nhật file này ở mục "Cập nhật file tiến độ" của [WORKFLOW.md](../WORKFLOW.md).

Trạng thái dùng chung: `Chưa bắt đầu`, `Đang làm`, `Cần sửa`, `Chờ review`, `Đã merge`, `Tạm hoãn`.

## Việc nền

Việc nền không có dòng riêng trên file chia việc. Người phụ trách theo dõi ở đây.

| Mã | Giai đoạn | Việc | Ưu tiên | Trạng thái |
|---|---|---|---|---|
| NEN-TEAM-01 | 1 | API nội bộ teams | M | Đã merge |

### NEN-TEAM-01 API nội bộ teams

Duy, Nam, Trường gọi các API này. Cần bảng `teams`, `team_members`, `team_settings` của UC-TEAM-01 trước. Duy dùng cho meeting-service nên làm sớm trong phần team.

| Endpoint | Bên gọi |
|---|---|
| `GET /internal/teams/{teamId}/members` | meeting-service, notification-service |
| `GET /internal/teams/{teamId}/members/{userId}` | meeting-service, task-service, ai-service |
| `GET /internal/teams/{teamId}/meeting-defaults` | meeting-service |

- [x] Ba endpoint trả đúng schema trong team-service-openapi.yaml
- [x] `/members` có tên hiển thị, email lấy từ auth `/internal/users/batch` (NEN-AUTH-01), có timeout và cache ngắn
- [x] Chỉ nhận token `client_credentials` của service có trong `x-allowed-callers`, service khác bị 403
- [x] Test controller cho trường hợp đúng, nhóm không tồn tại, người không phải thành viên, bên gọi sai

Xong khi `.\mvnw.cmd -pl team-service verify` qua và meeting-service gọi được (hoặc từ mock).

## Use case

Mã việc lấy theo file chia việc. Cột "Cần nền" là việc nền phải xong trước khi ghép thật.

| Mã việc | Use case | Tên | Giai đoạn | Trạng thái | Cần nền |
|---|---|---|---|---|---|
| MINH-06 | UC-TEAM-01 | Tạo nhóm | 1 | Đã merge | |
| MINH-07 | UC-TEAM-02 | Mời thành viên qua email hoặc mã mời | 1 | Đã merge | NEN-NOTI-01 (notification-service) |
| MINH-08 | UC-TEAM-03 | Tham gia nhóm bằng lời mời | 1 | Đã merge | |
| MINH-09 | UC-TEAM-04 | Quản lý thành viên | 1 | Đã merge | NEN-AUTH-01; NEN-MEET-01, NEN-TASK-01 để dữ liệu họp và việc khớp |
| MINH-10 | UC-TEAM-05 | Rời nhóm | 1 | Đã merge | NEN-MEET-01, NEN-TASK-01 |
| MINH-11 | UC-TEAM-06 | Đặt chính sách giám sát mặc định và ngoại lệ ứng dụng của nhóm | 1 | Đã merge | NEN-FOCUS-01 (focus-service) |
| MINH-12 | UC-TEAM-07 | Chọn chế độ LLM và thời gian lưu của nhóm | 1 | Đã merge | |
| MINH-31 | UC-ADM-05 | Xem thống kê sử dụng hệ thống | 5 | Đã merge | |
| NAM-16 | UC-ADM-02 | Đếm số nhóm dùng từng chế độ LLM cho SCR-19 | 5 | Đã merge | MINH-31 |

UC-TEAM-07 cần `/internal/llm-modes` của ai-service. Việc đó nằm trong NAM-16 (UC-ADM-02), không phải việc nền.

Chi tiết phần việc của từng dòng ở cột "Phần việc cần làm" của file chia việc.

## Nhật ký

Thêm dòng mới ở cuối bảng sau mỗi lần code.

| Ngày | Người | Mã | Đã làm |
|---|---|---|---|
| 2026-12-13 | Minh | | Tạo file tiến độ. Repo mới có khung service, chưa có entity nghiệp vụ |
| 2026-12-14 | Nam | MINH-06 | Trên `dev/nam`, thêm API tạo nhóm, danh sách nhóm của tôi và chi tiết nhóm. Tạo OWNER và hai cấu hình trong cùng giao dịch. Đã chạy `.\mvnw.cmd -pl team-service verify` (9 test, gồm gửi đồng thời cùng khóa trên H2). SCR-05/SCR-06 qua lint, test và build. Chờ ghép đăng nhập NEN-DESK-02 và kiểm tra với MySQL thật. |
| 2026-12-14 | Nam | MINH-07 | Trên `dev/nam`, thêm danh sách và gửi lời mời email theo lô, gia hạn, thu hồi, xử lý hết hạn, tạo và tắt mã mời. Khóa nhóm để kiểm giới hạn V04, ghi `team.member-invited` vào outbox cùng giao dịch. Đã chạy `.\mvnw.cmd -pl team-service verify` (14 test, có test H2 song song và mock REST auth). SCR-06 đã kiểm bằng mock. Chưa ghép MySQL, Kafka và SMTP thật. |
| 2026-12-14 | Nam | MINH-08 | Trên `dev/nam`, thêm bốn API xem lời mời của tôi, chấp nhận, từ chối và vào nhóm bằng mã. Kiểm email đã xác minh, hạn V05 và số thành viên V04 dưới khóa nhóm. Thêm thành viên và ghi outbox `team.member-joined` cùng giao dịch. Giới hạn nhập mã sai theo tài khoản trong bộ nhớ của mỗi tiến trình (10 lần/10 phút). Đã chạy `.\mvnw.cmd -pl team-service verify` (19 test, gồm H2, auth giả lập, tranh suất cuối và kiểm payload outbox). Docker Engine chưa chạy để ghép MySQL/Kafka thật. |
| 2026-12-14 | Nam | MINH-09 | Thêm API danh sách thành viên lấy tên từ auth, xóa thành viên và chuyển quyền OWNER. Ghi `team.member-removed` vào outbox cùng giao dịch xóa. Đã chạy `.\mvnw.cmd -pl team-service verify` (25 test). Đã kiểm hai yêu cầu chuyển quyền đồng thời, hoàn tác khi ghi outbox lỗi và thu hồi quyền trong lúc tra hồ sơ. Dùng H2 và auth giả lập. Chưa kiểm liên thông qua Kafka thật. |
| 2026-12-18 | Trường | MINH-10 | Trên `dev/truong`. `POST /api/v1/teams/{teamId}/leave`: khóa dòng `teams` như khi xóa và chuyển quyền, OWNER nhận 409 `OWNER_CANNOT_LEAVE` (mã mới), người ngoài nhóm và nhóm không tồn tại nhận 404. Xóa dòng `team_members` và ghi outbox `team.member-removed` lý do `LEFT`, `removedBy` bằng `userId`, cùng giao dịch. Đã chạy `.\mvnw.cmd -pl team-service clean verify` (30 test, 5 test mới): payload đúng hợp đồng, rời lần hai 404, chuyển quyền xong thì chủ cũ rời được, hoàn tác khi ghi outbox lỗi, rời đúng lúc trưởng nhóm xóa chỉ ra một sự kiện. Dùng H2. Chưa kiểm với MySQL, Kafka thật; meeting-service và task-service chưa nghe topic (NEN-MEET-01, NEN-TASK-01) |
| 2026-12-18 | Trường | MINH-11 | Trên `dev/truong`. `GET` và `PUT /api/v1/teams/{teamId}/focus-policy`: thành viên xem, chỉ OWNER sửa (403 `FORBIDDEN`, người ngoài nhóm 404). Kiểm `version` trước, rồi gọi `GET /internal/app-catalog/items` của focus-service (NEN-FOCUS-01) cho các khóa ngoại lệ, chỉ tin danh sách `found`; khóa thiếu hoặc sai dạng trả 400 `UNKNOWN_APP_CATEGORY`, danh sách rỗng thì không gọi. Lưu trong giao dịch có khóa dòng `teams`, kiểm lại OWNER, cập nhật có điều kiện `version` (409 `CONCURRENT_UPDATE`) và thay toàn bộ `team_app_exceptions`. focus-service lỗi hoặc trả thiếu dữ liệu thì trả 503 `FOCUS_SERVICE_UNAVAILABLE` (mã mới, cùng `UNKNOWN_APP_CATEGORY`). Đã chạy `.\mvnw.cmd -pl team-service clean verify` (39 test, 9 test mới): giá trị mặc định, lưu và thay ngoại lệ, không gọi focus khi danh sách rỗng, sai version, khóa lạ hoặc sai dạng, focus-service sập, sai dạng request, mất quyền OWNER trong lúc kiểm danh mục; client gọi đúng URL bằng `MockRestServiceServer`. Dùng H2. Chưa kiểm với MySQL và focus-service thật |
| 2026-12-18 | Trường | MINH-12 | Trên `dev/truong`. `GET` và `PUT /api/v1/teams/{teamId}/settings`: thành viên xem, chỉ OWNER sửa. Thời gian lưu kiểm theo C13 (phiên âm 30, 90, 180, 365; biên bản 180, 365 hoặc `null`), `minutesRetentionDays` phải có mặt trong body, sai thì 400 `VALIDATION_ERROR` trước khi kiểm quyền. Chỉ khi đổi chế độ LLM mới gọi `GET /internal/llm-modes` của ai-service, chế độ phải `enabled` (không xét `healthy`), không thì 409 `LLM_MODE_UNAVAILABLE`; ai-service lỗi thì 503 `AI_SERVICE_UNAVAILABLE` (hai mã mới). Lưu như MINH-11: kiểm version trước, ghi trong giao dịch có khóa dòng `teams`, kiểm lại OWNER, cập nhật có điều kiện `version`. Đã chạy `.\mvnw.cmd -pl team-service clean verify` (48 test, 9 test mới): giá trị mặc định, đổi chế độ và thời gian lưu, giữ chế độ thì không gọi ai-service (kể cả khi ai-service sập), sai version, chế độ chưa bật, giá trị ngoài C13, thiếu trường, mất quyền OWNER trong lúc kiểm chế độ; client đọc `enabled` bằng `MockRestServiceServer`. Dùng H2 và ai-service giả lập: `/internal/llm-modes` chưa có bên ai-service (Nam) |
| 2026-12-19 | Duy | NEN-TEAM-01 | Làm thay Minh trên `dev/duy`. `InternalTeamController`, `InternalTeamServiceImpl`: `GET /internal/teams/{id}/members` (chủ nhóm đứng đầu), `/members/{userId}`, `/meeting-defaults` (tên, múi giờ nhóm, `team_settings`, `team_focus_policies`). Tên, email lấy qua `MemberDirectory` (timeout 2 giây kết nối, 5 giây đọc), hồ sơ cache 60 giây trong bộ nhớ. Nhóm không có thì 404 `NOT_FOUND`; không phải thành viên thì `NOT_A_TEAM_MEMBER` với HTTP 404 theo OpenAPI, trả ngay ở controller vì mã này ở API người dùng là 400. auth-service không trả lời thì 503 `SERVICE_UNAVAILABLE`. Kiểm: `.\mvnw.cmd -pl team-service verify` qua, 6 test mới trong `InternalTeamApiTest`. Chưa gọi thử từ meeting-service thật |
| 2026-12-20 | Duy | NEN-TEAM-01 | PR #19 đã merge vào `main` |
| 2026-12-20 | Duy | DUY-19, DUY-21 | Cho task-service gọi `GET /internal/teams/{teamId}/meeting-defaults` để chụp `teamName` vào `tasks.team_name` (cột bắt buộc, không nguồn nào khác có tên nhóm). Thêm `task-service` vào `x-allowed-callers` trong OpenAPI, SVC_TASK vào luật `SecurityConfig`. Kiểm: `InternalTeamApiTest` thêm trường hợp SVC_TASK; `.\mvnw.cmd -pl team-service verify` qua. Cần báo Minh |
| 2026-12-21 | Duy | MINH-31 | Làm thay Minh. `AdminTeamController` `GET /admin/teams/stats?period=7d\|30d\|90d` (mặc định 30d), `TeamStatsQueries` một câu SQL đếm: `totalTeams` mọi nhóm, `newTeams` nhóm tạo trong kỳ, `averageMembers` tổng `team_members` chia tổng nhóm lúc gọi, làm tròn 1 chữ số, 0 khi chưa có nhóm. Không trả tên nhóm (BR-ADM-01). Cách đếm ghi trong OpenAPI. Kiểm: `AdminTeamStatsTest` 3 test (không có nhóm, đếm theo kỳ và trung bình, period sai, không phải admin, không token); `.\mvnw.cmd -pl team-service verify` qua 57 test |
| 2026-12-21 | Duy | MINH-31 | Mở PR #37 vào `main` |
| 2026-12-22 | Nam | NAM-16 | Bổ sung `llmModeCounts` vào `GET /api/v1/admin/teams/stats` và OpenAPI. Đếm mọi nhóm hiện dùng EXTERNAL_API hoặc INTERNAL, kể cả nhóm tạo trước kỳ thống kê. Đã chạy `.\mvnw.cmd -o -pl team-service verify` qua 57 test. |
| 2026-12-22 | Duy | NEN-INFRA-01 | Làm thay Minh. Seed `demo` thêm 4 thành viên nhóm. Kiểm: chạy migration và seed hai lần trên database trống, `verify` của service đạt, tạo "Nhóm MeetMate" do Duy làm trưởng nhóm |
| 2026-12-22 | Duy | MINH-07, MINH-08, MINH-09 | Chạy thật trên desktop qua Gateway: mời bằng email, nhận email ở Mailpit, chấp nhận lời mời, tạo mã mời, xóa thành viên |
| 2026-12-23 | Duy | MINH-07, MINH-09, MINH-11, MINH-12 | Làm thay Minh, cần báo Minh. Chưa merge. Bốn vai trò trong nhóm (C17): `PUT /teams/{id}/members/{userId}/role`, phó nhóm mời, xóa thư ký và thành viên, đổi cài đặt; Flyway V2 nới CHECK của `role`. Kiểm: `mvnw -pl team-service verify` qua 61 test; chạy V1, V2 trên MySQL thật với DB tạm |
