# Đặc tả use case MeetMate

Thư mục này đặc tả chi tiết 57 use case liệt kê ở mục 11 [SYSTEM-OVERVIEW.md](../../SYSTEM-OVERVIEW.md). Mỗi nhóm chức năng một file. Đặc tả bám theo decision log [project-clarifications.md](../project-clarifications.md) (C01 đến C15) và quy ước của [COMMON-ARCHITECTURE.md](../../COMMON-ARCHITECTURE.md).

| Phiên bản | Ngày | Trạng thái |
|---|---|---|
| 0.1 | 2026-12-13 | Bản nháp |
| 0.2 | 2026-12-13 | Chốt V01 đến V16 (C15) |

## Mục lục

| File | Nhóm | Use case |
|---|---|---|
| [01-auth.md](01-auth.md) | Tài khoản | UC-AUTH-01 đến UC-AUTH-05 |
| [02-team.md](02-team.md) | Nhóm | UC-TEAM-01 đến UC-TEAM-07 |
| [03-meeting.md](03-meeting.md) | Cuộc họp | UC-MEET-01 đến UC-MEET-10 |
| [04-transcript.md](04-transcript.md) | Phiên âm | UC-TRANS-01 đến UC-TRANS-04 |
| [05-minutes.md](05-minutes.md) | Biên bản | UC-SUM-01 đến UC-SUM-07 |
| [06-task.md](06-task.md) | Công việc | UC-TASK-01 đến UC-TASK-08 |
| [07-focus.md](07-focus.md) | Tập trung | UC-FOCUS-01 đến UC-FOCUS-08 |
| [08-notification.md](08-notification.md) | Thông báo | UC-NOTI-01 đến UC-NOTI-03 |
| [09-admin.md](09-admin.md) | Quản trị | UC-ADM-01 đến UC-ADM-05 |

## Mẫu đặc tả

Mỗi use case gồm các phần sau. Phần nào không có nội dung thì ghi "Không có".

| Phần | Nội dung |
|---|---|
| Bảng thông tin | Actor chính, actor phụ, service, ưu tiên, kích hoạt, tiền điều kiện, hậu điều kiện |
| Dữ liệu vào | Trường người dùng nhập và ràng buộc |
| Luồng chính | Các bước đánh số, mỗi bước một hành động của actor hoặc hệ thống |
| Luồng thay thế | Mã `A1`, `A2`; ghi rẽ từ bước nào, quay về bước nào |
| Ngoại lệ | Mã `E1`, `E2`; ghi mã lỗi trả về và cách hệ thống xử lý |
| Quy tắc nghiệp vụ | Mã `BR-<NHÓM>-<số>`, dùng lại được giữa các use case |
| Màn hình | Màn hình desktop liên quan, tên theo bảng màn hình bên dưới |

Ưu tiên theo MoSCoW: M (bắt buộc cho bản demo), S (nên có), C (có thì tốt). Use case mức C viết ngắn hơn.

## Quy ước chung cho mọi use case

1. Danh tính người dùng lấy từ JWT đã xác minh. Use case không nhận `userId` của người thao tác từ client (P4).
2. Desktop ẩn nút theo vai trò và trạng thái chỉ để dễ dùng. Service luôn kiểm lại vai trò, quyền sở hữu và trạng thái (P6).
3. Nút ghi dữ liệu chống bấm đúp. Thao tác tạo tài nguyên quan trọng gửi `Idempotency-Key` (P9).
4. Mọi lỗi trả về theo dạng `{code, message, timestamp, path}`. Desktop hiển thị câu tiếng Việt theo `code` (P12).
5. Màn hình dữ liệu có đủ bốn trạng thái: đang tải, rỗng, lỗi kèm nút thử lại, có dữ liệu.
6. Hành động không hoàn tác được (hủy họp, xóa thành viên, khóa tài khoản, kết thúc họp) có hộp thoại xác nhận nêu rõ hậu quả.
7. Thời gian lưu và truyền theo UTC. Desktop hiển thị theo múi giờ của nhóm, mặc định `Asia/Ho_Chi_Minh`.
8. Lỗi kết nối tới service khác trả mã `<SERVICE>_SERVICE_UNAVAILABLE` (503). Desktop báo "Hệ thống đang bận" và cho thử lại.

## Mã lỗi dùng chung

Mã lỗi riêng của từng use case ghi trong phần Ngoại lệ. Mã lỗi theo từng endpoint ghi ở response của file OpenAPI trong [docs/api](../api/README.md).

| Mã | HTTP | Khi nào |
|---|---|---|
| `VALIDATION_ERROR` | 400 | Dữ liệu vào sai ràng buộc; body kèm danh sách trường lỗi |
| `UNAUTHORIZED` | 401 | Thiếu token hoặc token hết hạn và refresh thất bại |
| `FORBIDDEN` | 403 | Có đăng nhập nhưng không đủ quyền |
| `NOT_FOUND` | 404 | Tài nguyên không tồn tại hoặc người dùng không được biết nó tồn tại |
| `CONCURRENT_UPDATE` | 409 | Dữ liệu đã bị người khác sửa (sai `version`) |
| `INVALID_STATE` | 409 | Thao tác không hợp lệ với trạng thái hiện tại của tài nguyên |
| `RATE_LIMITED` | 429 | Gọi quá giới hạn |
| `<SERVICE>_SERVICE_UNAVAILABLE` | 503 | Service đích timeout, lỗi 5xx hoặc không kết nối được |

Với tài nguyên thuộc nhóm hoặc cuộc họp mà người dùng không phải thành viên, service trả `NOT_FOUND` thay vì `FORBIDDEN`, để không lộ việc tài nguyên tồn tại.

## Màn hình desktop

| Mã | Màn hình | Use case chính |
|---|---|---|
| SCR-01 | Đăng nhập | UC-AUTH-02 |
| SCR-02 | Đăng ký và nhập OTP | UC-AUTH-01 |
| SCR-03 | Quên mật khẩu | UC-AUTH-04 |
| SCR-04 | Hồ sơ cá nhân | UC-AUTH-05 |
| SCR-05 | Danh sách nhóm | UC-TEAM-01, UC-TEAM-03 |
| SCR-06 | Chi tiết nhóm (thành viên, lời mời) | UC-TEAM-02, UC-TEAM-04, UC-TEAM-05 |
| SCR-07 | Cài đặt nhóm (giám sát, AI, thời gian lưu) | UC-TEAM-06, UC-TEAM-07 |
| SCR-08 | Lịch và danh sách cuộc họp | UC-MEET-03 |
| SCR-09 | Tạo, sửa cuộc họp | UC-MEET-01, UC-MEET-02, UC-FOCUS-01 |
| SCR-10 | Phòng chờ (điều khoản, kiểm tra mic và camera) | UC-MEET-04, UC-MEET-05 |
| SCR-11 | Phòng họp trực tiếp (phiên âm, điều khiển, trạng thái tập trung) | UC-MEET-06 đến UC-MEET-09, UC-TRANS-01, UC-FOCUS-03 |
| SCR-12 | Xem lại cuộc họp (phiên âm, audio, tìm kiếm) | UC-TRANS-02 đến UC-TRANS-04 |
| SCR-13 | Biên bản (xem, sửa, phát hành, xuất) | UC-SUM-02 đến UC-SUM-06 |
| SCR-14 | Duyệt công việc gợi ý | UC-TASK-02 |
| SCR-15 | Công việc (danh sách, Kanban, chi tiết) | UC-TASK-03 đến UC-TASK-06, UC-TASK-08 |
| SCR-16 | Báo cáo tập trung của cuộc họp | UC-FOCUS-05, UC-FOCUS-08 |
| SCR-17 | Dữ liệu tập trung của tôi | UC-FOCUS-06, UC-FOCUS-07 |
| SCR-18 | Trung tâm thông báo | UC-NOTI-01, UC-NOTI-03 |
| SCR-19 | Quản trị (người dùng, AI, giám sát, lưu trữ, thống kê) | UC-ADM-01 đến UC-ADM-05 |
| SCR-20 | Nhập file ghi âm | UC-MEET-10 |
| SCR-21 | Hỏi đáp về cuộc họp | UC-SUM-07 |

## Giá trị dùng trong đặc tả

Chủ dự án chốt V01 đến V16 theo bảng dưới ngày 2026-12-13, ghi ở [C15](../project-clarifications.md#c15-giá-trị-v01-đến-v16-trong-đặc-tả-use-case). Muốn đổi một giá trị thì thêm mục mới trong decision log, rồi sửa bảng này.

| Mã | Nội dung | Giá trị | Dùng ở |
|---|---|---|---|
| V01 | OTP đăng ký và đặt lại mật khẩu | 6 chữ số, hiệu lực 5 phút, sai tối đa 5 lần, gửi lại sau 60 giây, tối đa 5 lần gửi mỗi giờ cho một email | UC-AUTH-01, UC-AUTH-04 |
| V02 | Chính sách mật khẩu | Từ 8 ký tự, có cả chữ và số | UC-AUTH-01, UC-AUTH-04, UC-AUTH-05 |
| V03 | Khóa tạm khi đăng nhập sai | Sai 5 lần liên tiếp thì khóa 15 phút (brute force detection của Keycloak) | UC-AUTH-02 |
| V04 | Giới hạn nhóm | Tối đa 50 thành viên một nhóm | UC-TEAM-02, UC-TEAM-03 |
| V05 | Lời mời nhóm | Mã mời 8 ký tự; lời mời email và mã mời hiệu lực 7 ngày | UC-TEAM-02, UC-TEAM-03 |
| V06 | Bắt đầu họp sớm | Chủ trì bắt đầu được từ 30 phút trước giờ hẹn | UC-MEET-05, UC-MEET-06 |
| V07 | Thời lượng tối đa một cuộc họp | 4 giờ; quá thì hệ thống tự kết thúc | UC-MEET-09 |
| V08 | File ghi âm nhập | mp3, wav, m4a, webm; tối đa 500 MB và 4 giờ | UC-MEET-10 |
| V09 | Bộ đệm audio khi mất mạng | 60 giây mỗi client | UC-TRANS-01 |
| V10 | Ai xem được gì | Phiên âm và biên bản nháp: người được mời vào cuộc họp (biên bản nháp chỉ chủ trì sửa). Biên bản đã phát hành: mọi thành viên nhóm | UC-TRANS-02, UC-SUM-02 |
| V11 | Tạo lại tóm tắt | Tối đa 5 lần cho một cuộc họp | UC-SUM-04 |
| V12 | Nội dung tối thiểu để gọi LLM | Phiên âm từ 50 từ trở lên | UC-SUM-01 |
| V13 | Nhắc hạn công việc | Một lần khi còn 24 giờ; một lần khi vừa quá hạn | UC-TASK-07 |
| V14 | Ngưỡng tập trung mặc định (mức Vừa) | S1: nhắc sau 60 giây, cảnh báo sau thêm 120 giây. S2, S3 (camera): kéo dài 10 giây thì nhắc và cảnh báo cùng lúc, ở cả ba mức. S4: nhắc sau 5 phút, cảnh báo sau thêm 5 phút | UC-FOCUS-01 đến UC-FOCUS-04 |
| V15 | Hỏi đáp | Tối đa 20 câu mỗi người mỗi cuộc họp mỗi ngày; câu hỏi và câu trả lời không lưu | UC-SUM-07 |
| V16 | Lưu thông báo | 90 ngày | UC-NOTI-01 |

---

## Truy vết use case với service

| Service | Use case sở hữu chính |
|---|---|
| auth-service | UC-AUTH-01 đến 05, UC-ADM-01 |
| team-service | UC-TEAM-01 đến 07 |
| meeting-service | UC-MEET-01 đến 10, UC-SUM-02, 03, 05, 06 |
| ai-service | UC-TRANS-01 đến 04, UC-SUM-01, 04, 07, UC-TASK-01 (phần trích xuất), UC-ADM-02 |
| task-service | UC-TASK-01 (phần lưu) đến 08 |
| focus-service | UC-FOCUS-01, 04 đến 08, UC-ADM-03 |
| notification-service | UC-NOTI-01 đến 03 |
| Desktop (không cần server) | UC-FOCUS-02, UC-FOCUS-03 |
