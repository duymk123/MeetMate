# Use case nhóm Thông báo

Service chính: notification-service. Service nhận sự kiện Kafka, lưu thông báo trong app, gửi email và đẩy realtime qua STOMP `/ws/realtime`.

Loại thông báo:

| Loại | Sự kiện gốc | Người nhận | Trong app | Email mặc định |
|---|---|---|---|---|
| `TEAM_INVITED` | `team.member-invited` | Người được mời | Có (nếu đã có tài khoản) | Có |
| `TEAM_MEMBER_JOINED` | `team.member-joined` | Trưởng nhóm | Có | Không |
| `TEAM_MEMBER_REMOVED` | `team.member-removed` cho người bị xóa; `tasks.unassigned` cho trưởng nhóm | Người bị xóa; trưởng nhóm (danh sách việc mất người phụ trách) | Có | Có cho người bị xóa |
| `MEETING_SCHEDULED` | `meeting.scheduled` | Người được mời | Có | Có |
| `MEETING_UPDATED` | `meeting.updated` | Người được mời | Có | Có khi đổi giờ |
| `MEETING_CANCELLED` | `meeting.cancelled` | Người được mời | Có | Có |
| `MEETING_REMINDER` | Scheduler của notification-service, 15 phút trước giờ họp | Người được mời | Có | Không |
| `MEETING_STARTED` | `meeting.started` | Người được mời chưa vào phòng | Có | Không |
| `MINUTES_DRAFT_READY` | `summary.generated` | Chủ trì | Có | Không |
| `PROCESSING_FAILED` | `processing.failed` | Chủ trì | Có | Không |
| `MINUTES_PUBLISHED` | `minutes.published` | Mọi thành viên nhóm | Có | Có |
| `TASKS_SUGGESTED` | `tasks.suggested` | Chủ trì | Có | Không |
| `TASK_ASSIGNED` | `task.assigned`; `task.status-changed` sang `CANCELLED` | Người phụ trách mới, người phụ trách cũ; người phụ trách việc bị hủy (UC-TASK-05 A2) | Có | Có cho người mới; báo hủy chỉ trong app |
| `TASK_DONE` | `task.status-changed` sang `DONE` | Chủ trì cuộc họp nguồn hoặc người tạo | Có | Không |
| `TASK_DUE_SOON` | `task.due-soon` | Người phụ trách | Có | Có |
| `TASK_OVERDUE` | `task.overdue` | Người phụ trách; chủ trì nguồn hoặc người tạo | Có | Có |
| `FOCUS_REPORT_READY` | `focus.report-ready` | Chủ trì; người có cảnh báo | Có | Không |
| `FOCUS_DISPUTE_SUBMITTED` | `focus.warning-disputed` | Chủ trì | Có | Không |
| `FOCUS_DISPUTE_RESOLVED` | `focus.dispute-resolved` | Người giải trình | Có | Không |

Ghi chú: số việc gợi ý chỉ biết sau khi task-service lưu xong, nên task-service phát `tasks.suggested` (meetingId, số việc gợi ý) sau UC-TASK-01 bước 5. Topic này đã được thêm vào mục 7.3 SYSTEM-OVERVIEW. Hai topic `tasks.unassigned` và `focus.warning-disputed` được thêm khi viết [Kafka contract](../kafka/events.md), cùng lý do: notification-service cần dữ liệu mà chỉ service khác biết.

Quy tắc dùng chung của nhóm:

| Mã | Quy tắc |
|---|---|
| BR-NOTI-01 | Consumer dedup theo `messageId`; một sự kiện tạo tối đa một thông báo cho mỗi người nhận. |
| BR-NOTI-02 | Thông báo trong app lưu theo V16 rồi bị xóa. |
| BR-NOTI-03 | Email không chứa nội dung phiên âm. Email biên bản chỉ chứa tóm tắt chung và quyết định. |
| BR-NOTI-04 | Email gửi lỗi được thử lại có backoff; hết lượt thì ghi trạng thái lỗi, không chặn thông báo trong app. |

---

## UC-NOTI-01. Nhận thông báo trong ứng dụng và thông báo hệ điều hành

| Mục | Nội dung |
|---|---|
| Actor chính | Người dùng |
| Service | notification-service |
| Ưu tiên | M |
| Kích hoạt | notification-service nhận sự kiện ở bảng trên |
| Tiền điều kiện | Người nhận có tài khoản |
| Hậu điều kiện | Có bản ghi `notifications`; desktop đang mở nhận thông báo ngay |

Luồng chính:

1. notification-service nhận sự kiện, xác định người nhận, tạo `notifications` cho từng người (loại, tiêu đề, nội dung ngắn, link tới màn hình liên quan).
2. Service đẩy thông báo lên `/user/queue/notifications` của từng người nhận đang kết nối.
3. Desktop tăng số chưa đọc ở biểu tượng chuông và khay hệ thống.
4. Nếu cửa sổ MeetMate đang thu nhỏ hoặc không được chọn, desktop hiện thông báo của Windows.
5. Người dùng bấm thông báo: desktop mở màn hình theo link và đánh dấu đã đọc.

Luồng thay thế:

- A1. Mở SCR-18: danh sách thông báo mới nhất trước, lọc "Chưa đọc", nút "Đánh dấu đã đọc tất cả".
- A2. Desktop không chạy lúc có thông báo: khi mở app, desktop tải số chưa đọc và danh sách qua REST.
- A3. Đang trong cuộc họp: desktop không hiện thông báo Windows của loại không liên quan cuộc họp đó, chỉ tăng số chưa đọc.

Ngoại lệ: mất kết nối STOMP: desktop tự nối lại và tải lại thông báo bị lỡ qua REST theo mốc thông báo cuối đã nhận.

Quy tắc nghiệp vụ: BR-NOTI-01, BR-NOTI-02.

Màn hình: SCR-18, khay hệ thống, thông báo của Windows.

---

## UC-NOTI-02. Nhận email lời mời họp, biên bản, nhắc hạn

| Mục | Nội dung |
|---|---|
| Actor chính | Người dùng |
| Actor phụ | SMTP |
| Service | notification-service |
| Ưu tiên | S |
| Kích hoạt | Sự kiện thuộc loại có email (bảng trên) và người nhận bật email cho loại đó |
| Tiền điều kiện | Người nhận có email |
| Hậu điều kiện | Email được gửi, hoặc ghi trạng thái lỗi |

Luồng chính:

1. notification-service chọn template email theo loại, điền dữ liệu (tên nhóm, tiêu đề cuộc họp, giờ theo múi giờ nhóm, tên việc, hạn).
2. Service gửi email qua SMTP, ghi trạng thái gửi.
3. Email có link mở đúng màn hình trên desktop (đường dẫn dạng `meetmate://...`) và hướng dẫn cài MeetMate nếu chưa có.

Luồng thay thế: lời mời nhóm gửi tới email chưa có tài khoản: email hướng dẫn đăng ký bằng đúng email đó (UC-AUTH-01, A3).

Ngoại lệ: SMTP lỗi: BR-NOTI-04.

Quy tắc nghiệp vụ: BR-NOTI-03, BR-NOTI-04.

Màn hình: không có.

---

## UC-NOTI-03. Cấu hình kênh nhận thông báo

| Mục | Nội dung |
|---|---|
| Actor chính | Người dùng |
| Service | notification-service |
| Ưu tiên | C |
| Kích hoạt | Người dùng mở tab "Cài đặt" ở SCR-18 |
| Tiền điều kiện | Đang đăng nhập |
| Hậu điều kiện | `notification_preferences` cập nhật |

Luồng chính:

1. Desktop hiện bảng loại thông báo với hai cột: email, thông báo Windows. Thông báo trong app luôn bật.
2. Người dùng bật, tắt từng ô và bấm "Lưu".
3. notification-service lưu tùy chọn; các thông báo sau đó theo tùy chọn mới.

Luồng thay thế: không có.

Ngoại lệ: không có ngoại lệ riêng.

Quy tắc nghiệp vụ: email `TEAM_INVITED` không tắt được, vì người chưa có tài khoản chỉ nhận lời mời qua email. Email OTP do auth-service gửi, không thuộc tùy chọn này.

Màn hình: SCR-18.
