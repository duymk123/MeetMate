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
| NEN-NOTI-01 | 1 | Danh bạ người dùng | M | Chưa bắt đầu |

### NEN-NOTI-01 Danh bạ người dùng

Consumer `user.registered` ghi `user_directory` để tìm người nhận theo email.

- [ ] Entity và repository cho `user_directory` theo docs/database/notification/init.sql
- [ ] Consumer nghe topic `user.registered`, ghi `user_id`, `email` chữ thường, `display_name`, `synced_at`
- [ ] Dedup bằng `processed_events`; gửi lặp cùng message không ghi hai lần
- [ ] Payload sai hợp đồng đi thẳng `notification.dlq`; lỗi tạm thời retry 1, 2, 4 giây rồi vào DLQ
- [ ] Sau khi lưu, tạo thông báo trong app cho lời mời nhóm đang chờ gửi tới email này (làm khi có bảng `notifications` của UC-NOTI-01)
- [ ] Test bằng [user.registered.json](../docs/kafka/samples/user.registered.json)

Xong khi test consumer qua và gửi message mẫu vào Kafka thấy dòng mới trong `user_directory`.

## Use case

Mã việc lấy theo file chia việc. Cột "Cần nền" là việc nền phải xong trước khi ghép thật.

| Mã việc | Use case | Tên | Giai đoạn | Trạng thái | Cần nền |
|---|---|---|---|---|---|
| MINH-13 | UC-TEAM-02 | Mời thành viên qua email hoặc mã mời | 1 | Chờ review | NEN-NOTI-01 |
| MINH-16 | UC-NOTI-01 | Nhận thông báo trong ứng dụng và thông báo hệ điều hành | 2 | Chưa bắt đầu | NEN-MEET-02 (kiểm quyền SUBSCRIBE), NEN-DESK-03 (desktop-app) |
| MINH-17 | UC-MEET-01 | Lên lịch cuộc họp | 2 | Chưa bắt đầu | NEN-TEAM-01 (team-service) |
| MINH-18 | UC-MEET-06 | Bắt đầu cuộc họp | 2 | Chưa bắt đầu | |
| MINH-19 | UC-TRANS-01 | Phiên âm trực tiếp, hiển thị theo người nói | 2 | Chưa bắt đầu | NEN-MEET-02 |
| MINH-22 | UC-SUM-01 | Tự động tạo tóm tắt sau họp | 3 | Chưa bắt đầu | |
| MINH-23 | UC-TASK-02 | Duyệt công việc gợi ý | 3 | Chưa bắt đầu | |
| MINH-26 | UC-FOCUS-04 | Gửi cảnh báo khi vi phạm kéo dài, chủ trì thấy số người mất tập trung | 4 | Chưa bắt đầu | |
| MINH-32 | UC-TASK-07 | Nhắc hạn và báo quá hạn | 5 | Chưa bắt đầu | |
| MINH-33 | UC-NOTI-02 | Nhận email lời mời họp, biên bản, nhắc hạn | 5 | Chưa bắt đầu | |
| MINH-34 | UC-NOTI-03 | Cấu hình kênh nhận thông báo | 5 | Chưa bắt đầu | |

Chi tiết phần việc của từng dòng ở cột "Phần việc cần làm" của file chia việc.

## Nhật ký

Thêm dòng mới ở cuối bảng sau mỗi lần code.

| Ngày | Người | Mã | Đã làm |
|---|---|---|---|
| 2026-12-13 | Minh | | Tạo file tiến độ. Repo mới có khung service, chưa có entity nghiệp vụ |
| 2026-12-18 | Trường | MINH-13 | Trên `dev/truong`. Consumer `team.member-invited`, `team.member-joined`, `team.member-removed` qua `EventDecoder` (sai hợp đồng vào DLQ), mỗi message một transaction: claim `processed_events`, thêm `notifications` (giữ 90 ngày, link theo bảng `meetmate://` của desktop.md), thêm `email_deliveries` theo `notification_preferences` hoặc mặc định của 08-notification.md. `TEAM_INVITED`: email luôn gửi, có thông báo trong app khi email có trong `user_directory`, email chưa có tài khoản hướng dẫn đăng ký bằng đúng email đó. `TEAM_MEMBER_JOINED` cho trưởng nhóm, bỏ khi người tham gia là trưởng nhóm. `TEAM_MEMBER_REMOVED` cho người bị xóa, bỏ khi `LEFT`. Email người nhận lấy từ `user_directory`, thiếu thì gọi auth `/internal/users/batch` rồi lưu; auth lỗi thì hoàn tác để Kafka retry. Bộ gửi email định kỳ dùng template Thymeleaf trong `templates/email`, thử lại sau 1, 2, 4, 8 phút, lần thứ 5 lỗi thì `FAILED`. Giờ trong email theo `Asia/Ho_Chi_Minh` (ghi ở docs/database/notification/README.md). Thêm `spring-boot-starter-thymeleaf`, H2 cho test. Đã chạy `.\mvnw.cmd -pl notification-service clean verify` (14 test, 10 test mới, dùng ba file trong docs/kafka/samples): dedup, có và chưa có tài khoản, tùy chọn email, tra auth khi thiếu, auth sập thì hoàn tác, payload sai hợp đồng, gửi email và escape dữ liệu, lịch thử lại. Dùng H2, SMTP và auth giả lập; chưa kiểm với MySQL, Kafka, Mailpit thật vì Docker chưa chạy. NEN-NOTI-01 (Minh) chưa có nên `user_directory` chỉ có người đã được tra qua auth: lời mời tới email đã có tài khoản tạm thời chưa có thông báo trong app. Chưa làm: đẩy STOMP (MINH-16), `TEAM_MEMBER_REMOVED` cho trưởng nhóm từ `tasks.unassigned` |
