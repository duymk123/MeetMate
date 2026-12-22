# Tiến độ task-service

| Mục | Nội dung |
|---|---|
| Người phụ trách | Duy |
| Nhánh | `dev/duy` |
| Tài liệu | [06-task.md](../docs/use-cases/06-task.md), [task-service-openapi.yaml](../docs/api/task-service-openapi.yaml), [docs/database/task](../docs/database/task), [docs/kafka/events.md](../docs/kafka/events.md), [service-skeleton.md](../docs/architecture/service-skeleton.md) |

File này ghi phần code đã làm của service. Link PR, kết quả review và ngày merge vẫn ghi ở file chia việc trên Google Sheet. Cách cập nhật file này ở mục "Cập nhật file tiến độ" của [WORKFLOW.md](../WORKFLOW.md).

Trạng thái dùng chung: `Chưa bắt đầu`, `Đang làm`, `Cần sửa`, `Chờ review`, `Đã merge`, `Tạm hoãn`.

## Việc nền

Việc nền không có dòng riêng trên file chia việc. Người phụ trách theo dõi ở đây.

| Mã | Giai đoạn | Việc | Ưu tiên | Trạng thái |
|---|---|---|---|---|
| NEN-TASK-01 | 3 | Xử lý thành viên bị xóa khỏi nhóm | M | Đã merge |
| NEN-TASK-02 | 3 | API nội bộ tasks | M | Đã merge |

### NEN-TASK-01 Xử lý thành viên bị xóa khỏi nhóm

Consumer `team.member-removed`: bỏ người phụ trách. Cần bảng `tasks`, `task_history` của UC-TASK-01 trước.

- [x] Consumer nghe topic `team.member-removed`, dedup bằng `processed_events`
- [x] Bỏ người phụ trách ở các việc `OPEN`, `IN_PROGRESS` của người đó trong nhóm, ghi `task_history`
- [x] Phát `task.assigned` cho từng việc và một `tasks.unassigned` qua outbox
- [x] Payload sai hợp đồng đi thẳng `task.dlq`; lỗi tạm thời retry 1, 2, 4 giây rồi vào DLQ (docs/kafka/events.md)
- [x] Test bằng [team.member-removed.json](../docs/kafka/samples/team.member-removed.json), gửi lặp cùng message không đổi dữ liệu lần hai

Xong khi test consumer qua và gửi message mẫu vào Kafka thấy việc mất người phụ trách, có sự kiện phát ra.

### NEN-TASK-02 API nội bộ tasks

`GET /internal/tasks?meetingId=` trả việc của một cuộc họp. meeting-service gọi khi xuất biên bản (UC-SUM-06). ai-service nhận riêng tiêu đề và trạng thái các việc đã xử lý khi trích xuất lại (UC-SUM-04 A1).

- [x] Endpoint trả đúng schema trong task-service-openapi.yaml
- [x] Chỉ nhận token `client_credentials` của meeting-service và ai-service. Phân biệt dữ liệu theo bên gọi, chặn token người dùng và service khác
- [x] Test controller cho cuộc họp có việc, không có việc, bên gọi sai

Xong khi `.\mvnw.cmd -pl task-service verify` qua.

## Use case

Mã việc lấy theo file chia việc. Cột "Cần nền" là việc nền phải xong trước khi ghép thật.

| Mã việc | Use case | Tên | Giai đoạn | Trạng thái | Cần nền |
|---|---|---|---|---|---|
| DUY-19 | UC-TASK-01 | Tự động trích xuất công việc từ cuộc họp | 3 | Đã merge | NEN-TEAM-01 (team-service) |
| DUY-20 | UC-TASK-02 | Duyệt công việc gợi ý | 3 | Đã merge | |
| DUY-21 | UC-TASK-03 | Tạo công việc thủ công | 3 | Đã merge | NEN-TEAM-01 (team-service) |
| DUY-22 | UC-TASK-04 | Giao việc, đổi người phụ trách, đổi hạn | 3 | Đã merge | NEN-TEAM-01 (team-service) |
| DUY-23 | UC-TASK-05 | Cập nhật trạng thái công việc | 3 | Đã merge | |
| DUY-24 | UC-TASK-06 | Xem công việc của tôi và của nhóm | 3 | Đã merge | |
| DUY-25 | UC-TASK-08 | Xem nguồn gốc công việc | 3 | Đã merge | |
| DUY-34 | UC-TASK-07 | Nhắc hạn và báo quá hạn | 5 | Đã merge | |
| DUY-35 | UC-ADM-05 | Xem thống kê sử dụng hệ thống | 5 | Đã merge | |

Chi tiết phần việc của từng dòng ở cột "Phần việc cần làm" của file chia việc.

## Nhật ký

Thêm dòng mới ở cuối bảng sau mỗi lần code.

| Ngày | Người | Mã | Đã làm |
|---|---|---|---|
| 2026-12-13 | Duy | | Tạo file tiến độ. Repo mới có khung service, chưa có entity nghiệp vụ |
| 2026-12-20 | Duy | DUY-19, DUY-20, DUY-21 | Entity `Task`, `TaskSource`, `TaskHistory` theo V1, enum trạng thái, ưu tiên, nguồn, loại lịch sử. Thêm 3 mã lỗi `ASSIGNEE_NOT_TEAM_MEMBER`, `INVALID_STATE`, `TEAM_SERVICE_UNAVAILABLE`. Client `TeamClient` (thành viên, `teamName` qua `meeting-defaults`), `MeetingClient` (`GET /internal/meetings/{id}`, lỗi thành `SERVICE_UNAVAILABLE`), `UserDirectory` (`POST /internal/users/batch` của auth-service; lỗi thì tên rỗng, không hỏng thao tác). Hai quyền gọi mới đã thêm vào OpenAPI auth, team và cấu hình hai service đó (người dùng đồng ý, cần báo Minh) |
| 2026-12-20 | Duy | DUY-19 | Consumer `actionitems.extracted`: kiểm `itemKey` trùng (vào DLQ), hỏi team-service trước transaction (lỗi thì retry rồi DLQ, E2). Trong một transaction: dedup `processed_events`, `replaceSuggested` thì xóa cứng việc `SUGGESTED` cũ (A3), bỏ `itemKey` đã có của cùng `generation`, tạo `tasks` `SUGGESTED` và `task_sources`, người phụ trách gợi ý không còn trong nhóm thì để trống (BR-TASK-01), lịch sử `CREATED`, outbox `tasks.suggested` kể cả khi rỗng (A1). Không phát `tasks.unassigned`: topic này thuộc NEN-TASK-01 theo events.md |
| 2026-12-20 | Duy | DUY-20 | `GET /tasks/suggestions` theo `meetingId` (chủ trì hoặc OWNER, hỏi meeting-service) hoặc `teamId` (OWNER thấy cả nhóm, thành viên thấy cuộc họp mình chủ trì), có `pendingCount`. `POST /tasks/suggestions/review`: kiểm quyền và người phụ trách trước khi ghi (thành viên không phải chủ trì hay OWNER thì 403 cả request, người ngoài nhóm thấy `NOT_FOUND` từng việc). Mỗi quyết định một transaction: `INVALID_STATE`, `CONCURRENT_UPDATE`, `ASSIGNEE_NOT_TEAM_MEMBER`, `VALIDATION_ERROR` (REJECT kèm edits) ghi theo từng việc. `edits` phân biệt trường vắng mặt với null. Ghi lịch sử từng trường, `task.status-changed`, `task.assigned` (`REVIEW_ACCEPTED`) khi có người phụ trách |
| 2026-12-20 | Duy | DUY-21 | `POST /tasks` có `Idempotency-Key`: người tạo phải là thành viên (404), kiểm người phụ trách, có `meetingId` thì cuộc họp phải cùng nhóm và chụp tiêu đề, giờ bắt đầu, chủ trì. Tạo `OPEN`, lịch sử `CREATED`, `task.assigned` (`CREATED`) khi có người phụ trách. Cùng key cùng nội dung trả 200, khác nội dung trả 409. Kiểm: `SuggestionImportServiceImplTest` 7, `SuggestionServiceImplTest` 10, `TaskServiceImplTest` 4, `ActionItemsListenerTest` 2, `TaskControllerTest` 3, `SuggestionControllerTest` 3, `InternalClientsTest` 3; `.\mvnw.cmd -pl task-service verify` qua 37 test. Chưa khởi động jar trên MySQL vì Docker Desktop đang tắt; chưa chạy với ai-service thật vì NAM-09 chưa phát `actionitems.extracted` |
| 2026-12-20 | Duy | DUY-19, DUY-20, DUY-21 | Mở PR #26 vào `main` |
| 2026-12-20 | Duy | DUY-19, DUY-20, DUY-21 | PR #26 đã merge vào `main` |
| 2026-12-20 | Duy | DUY-22 | `PATCH /tasks/{taskId}` (BR-TASK-02): kiểm `version` rồi trạng thái (`OPEN`, `IN_PROGRESS`, khác thì `INVALID_STATE` kèm `currentStatus`), người phụ trách mới qua team-service. Trường vắng mặt giữ nguyên, `assigneeId: null` là bỏ người. Mỗi trường đổi một dòng `FIELD_CHANGED`; đổi người phụ trách (kể cả bỏ trống) phát `task.assigned` lý do `REASSIGNED` kèm người cũ; đổi hạn đặt lại `due_soon_notified_at`, `overdue_notified_at`. Không đổi gì thì không tăng `version`. Map thêm 5 cột vòng đời, nhắc hạn vào `Task` |
| 2026-12-20 | Duy | DUY-23 | `POST /start`, `/complete`, `/reopen` (BR-TASK-03), `/cancel` (BR-TASK-04): kiểm `version`, chuyển sai máy trạng thái trả `INVALID_TRANSITION` kèm `currentStatus` (mã mới), ghi `STATUS_CHANGED` với lý do trong `note`, outbox `task.status-changed` kèm `reason`. Đặt `started_at`, `completed_at` (mở lại về NULL), `cancelled_at`. `POST /notes`: người phụ trách, việc `OPEN`, `IN_PROGRESS`, `DONE`, trả 201 |
| 2026-12-20 | Duy | DUY-24 | `GET /tasks/me` (mặc định `OPEN`, `IN_PROGRESS`, theo hạn tăng dần) và `GET /tasks?teamId=` (thành viên nhóm, không có `SUGGESTED`, `REJECTED`): lọc trạng thái, người phụ trách, `unassigned`, cuộc họp, `due`, ưu tiên, `q`; `sort` `dueAt`, `createdAt`, `priority`, `updatedAt`, mặc định theo hạn. `TaskSearchRepository` dùng Criteria: việc không hạn xếp cuối, ưu tiên theo HIGH, MEDIUM, LOW, `q` thoát ký tự `%`, `_`. Trả `TaskPage` |
| 2026-12-20 | Duy | DUY-25 | `GET /tasks/{taskId}` (kèm `source`) và `GET /tasks/{taskId}/history` (mới nhất trước, có tên người đổi). Không có quyền xem trả 404. Ẩn nút mở phiên âm (UC-TASK-08 E1, E2) do desktop dựa vào lỗi 403, 404, 410 của `GET /api/v1/transcripts/{meetingId}/segments`, không thêm trường (người dùng đồng ý). Mọi thao tác trên việc, kể cả xem và duyệt việc gợi ý, yêu cầu đang là thành viên nhóm; sửa lại DUY-20 theo quy tắc này. Kiểm: `TaskLifecycleTest` 9, `TaskQueryServiceImplTest` 5, `TaskSearchRepositoryTest` 5 (H2), `TaskControllerTest` thêm 6, `SuggestionServiceImplTest` thêm 1; `.\mvnw.cmd -pl task-service verify` qua 63 test. Chưa khởi động jar trên MySQL vì Docker Desktop đang tắt |
| 2026-12-20 | Duy | DUY-22, DUY-23, DUY-24, DUY-25 | Mở PR #27 vào `main` |
| 2026-12-20 | Duy | DUY-22, DUY-23, DUY-24, DUY-25 | PR #27 đã merge vào `main` |
| 2026-12-20 | Duy | NEN-TASK-02 | `GET /internal/tasks?meetingId=` (`InternalTaskController`) trả `TaskSummary` của việc `OPEN`, `IN_PROGRESS`, `DONE` theo thứ tự tạo, tên người phụ trách lấy qua auth-service. SecurityConfig đã giới hạn `SVC_MEETING` từ trước. meeting-service gọi khi xuất biên bản (DUY-32) |
| 2026-12-20 | Duy | DUY-34 | `DueReminderScheduler` mỗi 15 phút (`meetmate.reminders.scan-delay-ms`). Tìm việc còn tối đa 24 giờ hoặc đã quá hạn, có người phụ trách, chưa có cờ, tối đa 200 việc mỗi lượt. Mỗi việc một transaction: đặt cờ bằng cập nhật có điều kiện theo `version` (không tăng `version`), rồi ghi outbox `task.due-soon` hoặc `task.overdue`. Múi giờ lấy từ `meeting-defaults` một lần mỗi nhóm mỗi lượt; nhóm lỗi thì để lượt sau. Đổi hạn đặt lại cờ qua `Task.changeDueAt` đã có từ DUY-22. Ghi chú `taskVersion` vào events.md. Phía notification là MINH-32 |
| 2026-12-20 | Duy | DUY-35 | `GET /admin/tasks/stats?period=` (`AdminTaskController`, `TaskStatsServiceImpl`), hai câu đếm gom theo trạng thái và nguồn. Cách đếm ghi trong OpenAPI |
| 2026-12-20 | Duy | NEN-TASK-02, DUY-34, DUY-35 | Kiểm: `DueReminderServiceImplTest` 5 và `TaskStatsServiceImplTest` 2 chạy trên H2 với outbox thật, `InternalAndAdminControllerTest` 5. `.\mvnw.cmd -pl task-service verify` qua 75 test. Chưa chạy với MySQL và Kafka thật vì Docker Desktop đang tắt |
| 2026-12-20 | Duy | NEN-TASK-02, DUY-34, DUY-35 | Mở PR #30 vào `main` |
| 2026-12-20 | Nam | NAM-09, NEN-TASK-02 | Cập nhật `GET /internal/tasks` theo phạm vi đã duyệt. SVC_AI nhận title, status của OPEN, IN_PROGRESS, DONE, REJECTED và CANCELLED. SVC_MEETING giữ nguyên bảng việc xuất biên bản. `.\mvnw.cmd -pl task-service verify` qua 77 test. Chạy JAR với MySQL, Kafka và ai-service để kiểm tạo và thay gợi ý. Dùng JWT thử và giả lập Keycloak, team-service, LLM. Cần Duy review thay đổi quyền nội bộ. |
| 2026-12-22 | Nam | NAM-09, NAM-10 | PR #43 đồng bộ main 08130b3. Kiểm tra lại API nội bộ và quyền service gọi sau khi đồng bộ. Kiểm tra bản ghép cục bộ các PR #42–#45 bằng `.\mvnw.cmd -o -pl task-service,team-service verify` qua 77 test task và 57 test team. |
| 2026-12-22 | Nam | NEN-TASK-01, MINH-09 | Xử lý xóa và rời nhóm trong một giao dịch, giữ việc đã hoàn tất. Chạy `mvnw.cmd -o -pl meeting-service,task-service verify` qua 79 test task. Chạy JAR với MySQL 8.4 và Kafka 3.8.1 riêng, gửi lặp team.member-removed và bản tin sai. Đã xác nhận một claim, 2 lịch sử, 2 task.assigned, 1 tasks.unassigned và 1 task.dlq. |
| 2026-12-22 | Duy | DUY-20 đến DUY-26 | Màn hình desktop duyệt việc gợi ý, bảng việc, danh sách, chi tiết việc (chi tiết ở `desktop-app/TIEN-DO.md`). Chạy thật: chấp nhận 3 việc, loại 1 việc, người được giao đổi trạng thái |
| 2026-12-23 | Duy | DUY-20 đến DUY-26 | Chưa merge. Phó nhóm và thư ký duyệt, giao, sửa, hủy mọi việc của nhóm như trưởng nhóm (C17, BR-TASK-02 đến BR-TASK-05). Kiểm: `mvnw -pl task-service verify` qua |
