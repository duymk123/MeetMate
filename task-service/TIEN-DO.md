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
| NEN-TASK-01 | 3 | Xử lý thành viên bị xóa khỏi nhóm | M | Chưa bắt đầu |
| NEN-TASK-02 | 3 | API nội bộ tasks | M | Chưa bắt đầu |

### NEN-TASK-01 Xử lý thành viên bị xóa khỏi nhóm

Consumer `team.member-removed`: bỏ người phụ trách. Cần bảng `tasks`, `task_history` của UC-TASK-01 trước.

- [ ] Consumer nghe topic `team.member-removed`, dedup bằng `processed_events`
- [ ] Bỏ người phụ trách ở các việc `OPEN`, `IN_PROGRESS` của người đó trong nhóm, ghi `task_history`
- [ ] Phát `task.assigned` cho từng việc và một `tasks.unassigned` qua outbox
- [ ] Payload sai hợp đồng đi thẳng `task.dlq`; lỗi tạm thời retry 1, 2, 4 giây rồi vào DLQ (docs/kafka/events.md)
- [ ] Test bằng [team.member-removed.json](../docs/kafka/samples/team.member-removed.json), gửi lặp cùng message không đổi dữ liệu lần hai

Xong khi test consumer qua và gửi message mẫu vào Kafka thấy việc mất người phụ trách, có sự kiện phát ra.

### NEN-TASK-02 API nội bộ tasks

`GET /internal/tasks?meetingId=` trả việc của một cuộc họp. meeting-service gọi khi xuất biên bản (UC-SUM-06).

- [ ] Endpoint trả đúng schema trong task-service-openapi.yaml
- [ ] Chỉ nhận token `client_credentials` của meeting-service, service khác bị 403
- [ ] Test controller cho cuộc họp có việc, không có việc, bên gọi sai

Xong khi `.\mvnw.cmd -pl task-service verify` qua.

## Use case

Mã việc lấy theo file chia việc. Cột "Cần nền" là việc nền phải xong trước khi ghép thật.

| Mã việc | Use case | Tên | Giai đoạn | Trạng thái | Cần nền |
|---|---|---|---|---|---|
| DUY-19 | UC-TASK-01 | Tự động trích xuất công việc từ cuộc họp | 3 | Chưa bắt đầu | NEN-TEAM-01 (team-service) |
| DUY-20 | UC-TASK-02 | Duyệt công việc gợi ý | 3 | Chưa bắt đầu | |
| DUY-21 | UC-TASK-03 | Tạo công việc thủ công | 3 | Chưa bắt đầu | NEN-TEAM-01 (team-service) |
| DUY-22 | UC-TASK-04 | Giao việc, đổi người phụ trách, đổi hạn | 3 | Chưa bắt đầu | NEN-TEAM-01 (team-service) |
| DUY-23 | UC-TASK-05 | Cập nhật trạng thái công việc | 3 | Chưa bắt đầu | |
| DUY-24 | UC-TASK-06 | Xem công việc của tôi và của nhóm | 3 | Chưa bắt đầu | |
| DUY-25 | UC-TASK-08 | Xem nguồn gốc công việc | 3 | Chưa bắt đầu | |
| DUY-34 | UC-TASK-07 | Nhắc hạn và báo quá hạn | 5 | Chưa bắt đầu | |
| DUY-35 | UC-ADM-05 | Xem thống kê sử dụng hệ thống | 5 | Chưa bắt đầu | |

Chi tiết phần việc của từng dòng ở cột "Phần việc cần làm" của file chia việc.

## Nhật ký

Thêm dòng mới ở cuối bảng sau mỗi lần code.

| Ngày | Người | Mã | Đã làm |
|---|---|---|---|
| 2026-12-13 | Duy | | Tạo file tiến độ. Repo mới có khung service, chưa có entity nghiệp vụ |
