# Tiến độ notification-service

| Mục | Nội dung |
|---|---|
| Người phụ trách | Minh |
| Nhánh | `dev/minh` |
| Tài liệu | [08-notification.md](../docs/use-cases/08-notification.md), [notification-service-openapi.yaml](../docs/api/notification-service-openapi.yaml), [docs/database/notification](../docs/database/notification), [docs/kafka/events.md](../docs/kafka/events.md), [service-skeleton.md](../docs/architecture/service-skeleton.md) |

File này ghi phần code đã làm của service. Link PR, kết quả review và ngày merge vẫn ghi ở file chia việc trên Google Sheet. Cách cập nhật file này ở mục "Cập nhật file tiến độ" của [WORKFLOW.md](../WORKFLOW.md).

Trạng thái dùng chung: `Chưa bắt đầu`, `Đang làm`, `Cần sửa`, `Chờ review`, `Đã merge`, `Tạm hoãn`.

## Việc nền

Việc nền không có dòng riêng trên file chia việc. Người phụ trách theo dõi ở đây.

| Mã | Giai đoạn | Việc | Ưu tiên | Trạng thái |
|---|---|---|---|---|
| NEN-NOTI-01 | 1 | Danh bạ người dùng | M | Đã merge |

### NEN-NOTI-01 Danh bạ người dùng

Consumer `user.registered` ghi `user_directory` để tìm người nhận theo email.

- [x] Entity và repository cho `user_directory` theo docs/database/notification/init.sql
- [x] Consumer nghe topic `user.registered`, ghi `user_id`, `email` chữ thường, `display_name`, `synced_at`
- [x] Dedup bằng `processed_events`; gửi lặp cùng message không ghi hai lần
- [x] Payload sai hợp đồng đi thẳng `notification.dlq`; lỗi tạm thời retry 1, 2, 4 giây rồi vào DLQ
- [x] Sau khi lưu, tạo thông báo trong app cho lời mời nhóm đang chờ gửi tới email này (làm khi có bảng `notifications` của UC-NOTI-01)
- [x] Test bằng [user.registered.json](../docs/kafka/samples/user.registered.json)

Xong khi test consumer qua và gửi message mẫu vào Kafka thấy dòng mới trong `user_directory`.

## Use case

Mã việc lấy theo file chia việc. Cột "Cần nền" là việc nền phải xong trước khi ghép thật.

| Mã việc | Use case | Tên | Giai đoạn | Trạng thái | Cần nền |
|---|---|---|---|---|---|
| MINH-13 | UC-TEAM-02 | Mời thành viên qua email hoặc mã mời | 1 | Đã merge | NEN-NOTI-01 |
| MINH-16 | UC-NOTI-01 | Nhận thông báo trong ứng dụng và thông báo hệ điều hành | 2 | Đã merge | NEN-MEET-02 (kiểm quyền SUBSCRIBE), NEN-DESK-03 (desktop-app) |
| MINH-17 | UC-MEET-01 | Lên lịch cuộc họp | 2 | Đã merge | NEN-TEAM-01 (team-service) |
| MINH-18 | UC-MEET-06 | Bắt đầu cuộc họp | 2 | Đã merge | |
| MINH-19 | UC-TRANS-01 | Phiên âm trực tiếp, hiển thị theo người nói | 2 | Đã merge | NEN-MEET-02 |
| MINH-22 | UC-SUM-01 | Tự động tạo tóm tắt sau họp | 3 | Đã merge | |
| MINH-23 | UC-TASK-02 | Duyệt công việc gợi ý | 3 | Đã merge | |
| MINH-26 | UC-FOCUS-04 | Gửi cảnh báo khi vi phạm kéo dài, chủ trì thấy số người mất tập trung | 4 | Đã merge | |
| MINH-32 | UC-TASK-07 | Nhắc hạn và báo quá hạn | 5 | Đã merge | DUY-34 (task-service phát sự kiện) |
| MINH-33 | UC-NOTI-02 | Nhận email lời mời họp, biên bản, nhắc hạn | 5 | Đã merge | |
| MINH-34 | UC-NOTI-03 | Cấu hình kênh nhận thông báo | 5 | Đã merge | |

Chi tiết phần việc của từng dòng ở cột "Phần việc cần làm" của file chia việc.

## Nhật ký

Thêm dòng mới ở cuối bảng sau mỗi lần code.

| Ngày | Người | Mã | Đã làm |
|---|---|---|---|
| 2026-12-13 | Minh | | Tạo file tiến độ. Repo mới có khung service, chưa có entity nghiệp vụ |
| 2026-12-18 | Trường | MINH-13 | Trên `dev/truong`. Consumer `team.member-invited`, `team.member-joined`, `team.member-removed` qua `EventDecoder` (sai hợp đồng vào DLQ), mỗi message một transaction: claim `processed_events`, thêm `notifications` (giữ 90 ngày, link theo bảng `meetmate://` của desktop.md), thêm `email_deliveries` theo `notification_preferences` hoặc mặc định của 08-notification.md. `TEAM_INVITED`: email luôn gửi, có thông báo trong app khi email có trong `user_directory`, email chưa có tài khoản hướng dẫn đăng ký bằng đúng email đó. `TEAM_MEMBER_JOINED` cho trưởng nhóm, bỏ khi người tham gia là trưởng nhóm. `TEAM_MEMBER_REMOVED` cho người bị xóa, bỏ khi `LEFT`. Email người nhận lấy từ `user_directory`, thiếu thì gọi auth `/internal/users/batch` rồi lưu; auth lỗi thì hoàn tác để Kafka retry. Bộ gửi email định kỳ dùng template Thymeleaf trong `templates/email`, thử lại sau 1, 2, 4, 8 phút, lần thứ 5 lỗi thì `FAILED`. Giờ trong email theo `Asia/Ho_Chi_Minh` (ghi ở docs/database/notification/README.md). Thêm `spring-boot-starter-thymeleaf`, H2 cho test. Đã chạy `.\mvnw.cmd -pl notification-service clean verify` (14 test, 10 test mới, dùng ba file trong docs/kafka/samples): dedup, có và chưa có tài khoản, tùy chọn email, tra auth khi thiếu, auth sập thì hoàn tác, payload sai hợp đồng, gửi email và escape dữ liệu, lịch thử lại. Dùng H2, SMTP và auth giả lập; chưa kiểm với MySQL, Kafka, Mailpit thật vì Docker chưa chạy. NEN-NOTI-01 (Minh) chưa có nên `user_directory` chỉ có người đã được tra qua auth: lời mời tới email đã có tài khoản tạm thời chưa có thông báo trong app. Chưa làm: đẩy STOMP (MINH-16), `TEAM_MEMBER_REMOVED` cho trưởng nhóm từ `tasks.unassigned` |
| 2026-12-19 | Duy | NEN-NOTI-01 | Làm thay Minh trên `dev/duy`. `UserEventsListener` nghe `user.registered`; `UserEventsServiceImpl` claim `processed_events`, ghi đè `user_directory` (email chữ thường, tên hiển thị tối đa 50 ký tự) vì đây là nguồn chính so với bản tạm tra từ auth. Rồi tìm email lời mời `TEAM_INVITED` có `user_id` NULL gửi tới email này trong 7 ngày (V05), mỗi nhóm một thông báo `TEAM_INVITED` theo lời mời mới nhất. `template_data` của email lời mời có thêm `teamId` để gom theo nhóm. notification-service không biết lời mời bị thu hồi; thông báo dẫn tới SCR-05 nên không dẫn sai. Kiểm: `UserEventsConsumerTest` 4 test |
| 2026-12-19 | Duy | MINH-16 | Làm thay Minh trên `dev/duy`, phần backend. REST `GET /api/v1/notifications` (unreadOnly, after, page, size 1 đến 100, mới nhất trước, chỉ thông báo còn hạn), `GET /unread-count`, `POST /{id}/read` (gọi lại vẫn 204, của người khác 404), `POST /read-all`. Hub STOMP `/ws/realtime` (`WebSocketConfig`): JWT ở CONNECT kiểm bằng cùng `JwtDecoder` và converter của REST, token service bị từ chối; SUBSCRIBE theo `SubscriptionPolicy` (`/user/queue/notifications`; `/topic/meetings/{id}/state`, `/transcript` cho người được mời chưa REMOVED; `/focus` chỉ chủ trì) qua meeting `/internal/meetings/{id}/participants/{userId}`, cache 30 giây; SEND bị chặn; lỗi trả frame ERROR `message` là `UNAUTHORIZED` hoặc `FORBIDDEN` rồi đóng. Token hết hạn giữa phiên thì frame MESSAGE đổi thành ERROR `UNAUTHORIZED`. Giới hạn theo mục 16 COMMON-ARCHITECTURE, heart-beat 10000,10000, simple broker giữ thứ tự. Mọi thông báo đi qua `NotificationWriter`, đẩy `/user/queue/notifications` sau commit (`RealtimePusher`), đẩy lỗi chỉ log. Origin lấy từ `meetmate.realtime.allowed-origins` (mặc định Vite dev). `RetentionCleaner` dọn hằng ngày: thông báo quá hạn (V16), email quá 30 ngày, lịch nhắc đã xong quá 7 ngày. Kiểm: `NotificationApiTest` 6 test, `RealtimeHubTest` 8 test chạy server và client STOMP thật. Còn thiếu: thông báo hệ điều hành và STOMP client ở desktop (phần của Trường); origin của bản desktop đóng gói |
| 2026-12-19 | Duy | MINH-17 | Làm thay Minh trên `dev/duy`. `MeetingEventsListener` nghe `meeting.scheduled`, `meeting.updated`, `meeting.cancelled`, `meeting.started`. scheduled: `MEETING_SCHEDULED` và email mời cho người được mời trừ chủ trì, giờ theo múi giờ của cuộc họp; đặt `meeting_reminders` trừ khi họp ngay. updated: người mới thêm nhận `MEETING_SCHEDULED`, người bị bỏ nhận `MEETING_CANCELLED`, người còn lại (trừ chủ trì, người sửa) nhận `MEETING_UPDATED`, email chỉ khi đổi giờ, nhắc đồng ý lại khi `termsChanged`; chỉ đổi `inviteeIds` thì người còn lại không bị báo. Lịch nhắc chỉ ghi khi `meetingVersion` lớn hơn, đổi giờ thì về PENDING. cancelled: báo mọi người trừ `cancelledBy`, hủy lịch nhắc. started: hủy lời nhắc chưa gửi (người dùng đồng ý làm phần này trước MINH-18; thông báo `MEETING_STARTED` vẫn để MINH-18). `MeetingReminderScheduler` 30 giây một lần, `FOR UPDATE SKIP LOCKED`, `MEETING_REMINDER` chỉ trong app cho mọi người được mời, quá giờ họp thì SKIPPED. Thêm template meeting-scheduled, meeting-updated, meeting-cancelled. Tách `RecipientEmails` dùng chung với consumer nhóm. Kiểm: `MeetingEventsConsumerTest` 12 test; `.\mvnw.cmd -pl notification-service verify` qua 44 test; các câu SQL mới chạy được trên MySQL 8.4 dựng từ `V1__init.sql`. Chưa chạy với Kafka thật |
| 2026-12-19 | Duy | MINH-18 | Làm thay Minh trên `dev/duy`. `MeetingEventsListener` nghe thêm `meeting.paused`, `meeting.resumed`, `meeting.ended`, `participant.joined`, `participant.left`; `MeetingStateServiceImpl` claim `processed_events` rồi đẩy `MeetingStateMessage` lên `/topic/meetings/{id}/state` sau commit (`RealtimePusher.onState`). started: `STATUS_CHANGED` LIVE kèm `autoEndAt`, `offsetMs` 0; paused, resumed: `STATUS_CHANGED` PAUSED, LIVE kèm `offsetMs`; ended: ENDED; participant.*: `PARTICIPANT_JOINED`, `PARTICIPANT_LEFT` kèm `userId`, `status` là trạng thái cuộc họp. Trường rỗng bỏ khỏi JSON. Người dùng đồng ý thêm: `meeting.cancelled` đẩy `STATUS_CHANGED` CANCELLED, `meeting.updated` có `termsChanged` đẩy `POLICY_UPDATED` kèm `termsVersion` (`MeetingUpdated` nhận thêm `termsVersion`). `MEETING_STARTED` cho người được mời `INVITED` hoặc `LEFT`, trừ chủ trì; email mặc định tắt, template `meeting-started`. Người bị bỏ (`participant.left` REMOVED, `removedInviteeIds`) mất quyền ngay: `MeetingAccessRevoker` xóa cache quyền, `RevokedTopicInterceptor` đổi frame kế tiếp của topic cuộc họp thành ERROR `FORBIDDEN`; được mời lại thì gỡ đánh dấu. Chỉ đúng khi chạy một instance, như simple broker. Đã ghi vào notification OpenAPI. Kiểm: `MeetingStateConsumerTest` 7 test, `RealtimeHubTest` thêm 1 test qua hub thật |
| 2026-12-19 | Duy | MINH-19 | Làm thay Minh trên `dev/duy`. `TranscriptEventsListener` nghe `transcript.segment-finalized`, kiểm hợp đồng (độ tin cậy 0 đến 1, mốc không âm), đẩy nguyên đoạn `TranscriptSegmentMessage` lên `/topic/meetings/{id}/transcript`, không lưu. Người dùng đồng ý không claim `processed_events` vì topic có lưu lượng cao nhất; desktop bỏ đoạn trùng theo `segmentId`, đã ghi vào notification OpenAPI. Không log văn bản: `toString` của event và message không in `text`, `speakerName`; lỗi giải mã không mang nội dung (có test). Kiểm: `.\mvnw.cmd -pl notification-service verify` qua 52 test. ai-service chưa phát topic này (NAM-03), test dùng `docs/kafka/samples/transcript.segment-finalized.json`; chưa chạy với Kafka thật |
| 2026-12-20 | Duy | NEN-NOTI-01, MINH-16, MINH-17 | PR #19 đã merge vào `main`. MINH-16 giữ `Đang làm` vì phần desktop chưa làm |
| 2026-12-20 | Duy | MINH-18, MINH-19 | PR #21 đã merge vào `main` |
| 2026-12-20 | Duy | MINH-22 | Làm thay Minh trên `dev/duy`. `MinutesEventsListener`: `processing.progressed` đẩy `/topic/meetings/{id}/state` kind `PROCESSING_CHANGED`; `summary.generated` tạo `MINUTES_DRAFT_READY` cho chủ trì (lần tạo lại ghi "Bản tóm tắt mới"); `processing.failed` tạo `PROCESSING_FAILED` theo `reason`, nhắc "Tạo lại" khi `retryable`, và đẩy `PROCESSING_CHANGED` trạng thái `FAILED`; `minutes.published` báo và gửi email (template `minutes-published`, chỉ tóm tắt chung và quyết định) cho mọi thành viên qua `GET /internal/teams/{teamId}/members`, trừ người phát hành. Payload AI không có tên cuộc họp nên câu thông báo viết chung. Loại mặc định không gửi email dùng template chung `notification-notice` khi người dùng tự bật. Đã sửa events.md mục `processing.failed` |
| 2026-12-20 | Duy | MINH-23 | Làm thay Minh trên `dev/duy`. `TaskEventsListener`: `tasks.suggested` tạo `TASKS_SUGGESTED` cho chủ trì, bỏ qua khi 0 việc; `tasks.unassigned` báo trưởng nhóm danh sách việc mất người phụ trách (`TEAM_MEMBER_REMOVED`, chỉ trong app); `task.assigned` báo người mới kèm email (template `task-assigned`) và người cũ chỉ trong app, bỏ qua `MEMBER_REMOVED`; `task.status-changed` sang `DONE` báo chủ trì nguồn hoặc người tạo, sang `CANCELLED` báo người phụ trách bằng `TASK_ASSIGNED` chỉ trong app. Không báo người cho thao tác của chính họ. Hạn việc theo giờ Việt Nam vì payload không có múi giờ nhóm (README DB, 08-notification.md, events.md đã sửa). Ghi thêm cột `notifications.task_id`. Kiểm: `MinutesEventsConsumerTest` 6, `TaskEventsConsumerTest` 7, `TeamMembersTest` 2; `.\mvnw.cmd -pl notification-service verify` qua 67 test. Chưa chạy với Kafka và MySQL thật vì Docker Desktop đang tắt |
| 2026-12-20 | Duy | MINH-22, MINH-23 | Mở PR #28 vào `main` |
| 2026-12-20 | Duy | MINH-22, MINH-23 | PR #28 đã merge vào `main` |
| 2026-12-20 | Duy | MINH-26 | Làm thay Minh trên `dev/duy`. `FocusEventsListener`: `focus.live-status` đẩy `FocusLiveStatusMessage` (chỉ `meetingId`, hai con số, `updatedAt`) lên `/topic/meetings/{id}/focus` sau commit, bỏ message có `sequence` không mới hơn bản đã đẩy (`FocusLiveSequences` giữ trong bộ nhớ, xóa khi `meeting.ended`, người dùng đồng ý); `focus.report-ready` báo chủ trì (link SCR-16) và từng người có cảnh báo kèm hạn giải trình (link `focus/me`), chủ trì có cảnh báo thì gộp một thông báo; `focus.warning-disputed` báo chủ trì kèm hạn xử lý; `focus.dispute-resolved` báo người giải trình theo `decision`. Hạn theo giờ Việt Nam. Bốn loại mặc định chỉ trong app, email qua `notification-notice` khi người dùng tự bật. Đã sửa desktop.md (bảng link), events.md (`focus.report-ready`), README DB. Kiểm: `FocusEventsConsumerTest` 5; `.\mvnw.cmd -pl notification-service verify` qua 72 test. Chưa chạy với Kafka thật vì Docker Desktop đang tắt |
| 2026-12-20 | Duy | MINH-26 | Mở PR #29 vào `main` |
| 2026-12-20 | Duy | MINH-26 | PR #29 đã merge vào `main` |
| 2026-12-21 | Duy | MINH-32 | Làm thay Minh. `TaskEventsListener` nghe thêm `task.due-soon`, `task.overdue` (record `TaskDue`, `dueAt`, `assigneeId`, `timezone` bắt buộc, múi giờ sai vào DLQ). Thêm `TASK_DUE_SOON`, `TASK_OVERDUE` (email mặc định bật) vào `NotificationType`. due-soon: `TASK_DUE_SOON` cho người phụ trách. overdue: `TASK_OVERDUE` cho người phụ trách và cho chủ trì cuộc họp nguồn, không có thì người tạo việc; trùng người phụ trách thì chỉ một thông báo. Cả hai kèm email theo tùy chọn, template `task-due-soon`, `task-overdue` (câu khác nhau cho người phụ trách và chủ trì), hạn theo `timezone` của nhóm trong payload, link `meetmate://tasks/{id}`. Kiểm: `TaskEventsConsumerTest` thêm 3 test dùng `docs/kafka/samples/task.due-soon.json`, `task.overdue.json` (dedup, múi giờ khác, chủ trì hoặc người tạo, tắt email, payload sai). Chưa chạy với Kafka thật |
| 2026-12-21 | Duy | MINH-33 | Làm thay Minh. Hàng đợi `email_deliveries`, thử lại 1, 2, 4, 8 phút rồi `FAILED` đã có từ MINH-13, giữ nguyên. Thêm dòng hướng dẫn cài MeetMate (UC-NOTI-02 bước 3) cho `meeting-cancelled`, `meeting-started`, `notification-notice`. `EmailTemplatesTest` dựng mọi template trong `templates/email` bằng SpEL như lúc chạy, cả nhánh true và false của cờ, kiểm có link và hướng dẫn cài. Chưa gửi thử qua Mailpit |
| 2026-12-21 | Duy | MINH-34 | Làm thay Minh. `PreferenceController` `GET`, `PUT /api/v1/notifications/preferences`, `PreferenceServiceImpl`, `PreferenceQueries`. GET luôn đủ 19 loại; mặc định email theo `NotificationType.emailByDefault`, thông báo Windows bật cho mọi loại (người dùng đồng ý, đã ghi OpenAPI). PUT chỉ đổi loại có trong `items`, bằng mặc định thì xóa dòng; loại trùng, loại lạ, thiếu trường, tắt email `TEAM_INVITED` trả 400 `VALIDATION_ERROR`. Consumer đọc cùng bảng qua `RecipientEmails.wants`. Kiểm: `PreferenceApiTest` 3 test; `.\mvnw.cmd -pl notification-service verify` qua 80 test. Phần màn hình SCR-18 và việc desktop đọc `osNotification` thuộc desktop |
| 2026-12-21 | Duy | MINH-32, MINH-33, MINH-34 | Mở PR #37 vào `main` |
| 2026-12-22 | Duy | NEN-GW-04 | Làm thay Minh, cần báo Minh. Thêm `file://` vào `allowed-origins` mặc định của `/ws/realtime`, vì bản desktop đóng gói gửi `Origin: file://` khi mở WebSocket. Thêm test vào `RealtimeHubTest`; `.\mvnw.cmd -pl notification-service verify` qua 81 test |
| 2026-12-22 | Duy | NEN-INFRA-01 | Làm thay Minh. Seed `demo` thêm 4 thành viên nhóm. Kiểm: chạy migration và seed hai lần trên database trống, `verify` của service đạt |
| 2026-12-22 | Duy | MINH-16, MINH-34 | Màn hình thông báo và cài đặt kênh nhận trên desktop (chi tiết ở `desktop-app/TIEN-DO.md`). Chạy thật: thông báo giao việc, phát hành biên bản hiện trong app và về Mailpit |
| 2026-12-23 | Duy | MINH-18 | Làm thay Minh, cần báo Minh. Chưa merge. Nghe `participant.media-changed`, đẩy `/topic/meetings/{id}/state` kind `PARTICIPANT_MEDIA_CHANGED`. Kiểm: `mvnw -pl notification-service verify` qua |
| 2026-12-23 | Duy | MINH-18 | Làm thay Minh, cần báo Minh. Chưa merge. Sửa test chập chờn `RealtimeHubTest`: chờ CONNECTED gửi xong rồi mới gửi lệnh bị từ chối. Kiểm: `mvnw -pl notification-service verify` qua |
