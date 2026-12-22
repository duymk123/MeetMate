# Use case nhóm Quản trị

Actor: quản trị viên, có realm role `ADMIN` trong Keycloak. Mọi endpoint quản trị nằm dưới `/api/v1/admin/**`, Gateway và service đều kiểm `hasRole('ADMIN')` (mục 7.1 COMMON-ARCHITECTURE).

Quy tắc dùng chung của nhóm:

| Mã | Quy tắc |
|---|---|
| BR-ADM-01 | Admin không tự động xem được nội dung cuộc họp, phiên âm, biên bản, công việc, dữ liệu giám sát của nhóm mà admin không phải thành viên. |
| BR-ADM-02 | API key và secret không nhập qua giao diện. Chúng nằm trong biến môi trường của service; giao diện chỉ cho biết đã cấu hình hay chưa. |
| BR-ADM-03 | Mọi thay đổi cấu hình hệ thống ghi nhật ký: admin nào, đổi gì, giá trị cũ, giá trị mới, thời điểm. |
| BR-ADM-04 | Cấu hình hệ thống thuộc service dùng nó: cấu hình AI ở ai-service, cấu hình giám sát ở focus-service, quản lý người dùng ở auth-service. |

---

## UC-ADM-01. Quản lý người dùng

| Mục | Nội dung |
|---|---|
| Actor chính | Quản trị viên |
| Actor phụ | Keycloak |
| Service | auth-service |
| Ưu tiên | M |
| Kích hoạt | Admin mở tab "Người dùng" ở SCR-19 |
| Tiền điều kiện | Người thao tác có role `ADMIN` |
| Hậu điều kiện | Tài khoản bị khóa (Keycloak `enabled = false`, mọi phiên bị thu hồi) hoặc được mở khóa |

Luồng chính:

1. SCR-19 hiện danh sách người dùng: họ tên, email, ngày tạo, trạng thái, role. Tìm theo tên hoặc email, phân trang.
2. Admin chọn một người dùng và bấm "Khóa tài khoản", nhập lý do (bắt buộc, tối đa 500 ký tự).
3. Desktop xác nhận: người này bị đăng xuất khỏi mọi máy và không đăng nhập được tới khi mở khóa.
4. auth-service đặt `enabled = false` ở Keycloak, thu hồi mọi phiên, lưu lý do và người khóa.
5. Desktop của người bị khóa nhận lỗi ở lần làm mới token kế tiếp và chuyển về SCR-01 với thông báo tài khoản bị khóa.

Luồng thay thế:

- A1. Mở khóa: admin bấm "Mở khóa", auth-service đặt `enabled = true`.
- A2. Xem chi tiết: hồ sơ, số nhóm đang tham gia, lần đăng nhập gần nhất (lấy từ Keycloak).

Ngoại lệ:

- E1. Không phải admin: `FORBIDDEN` (403).
- E2. Tự khóa chính mình: `CANNOT_DISABLE_SELF` (409).
- E3. Keycloak lỗi: `IDENTITY_PROVIDER_UNAVAILABLE` (503).

Quy tắc nghiệp vụ: BR-ADM-01, BR-ADM-03. Người bị khóa vẫn là thành viên các nhóm; cuộc họp `LIVE` họ đang tham gia ngắt luồng audio của họ khi token hết hạn.

Màn hình: SCR-19.

---

## UC-ADM-02. Cấu hình AI

| Mục | Nội dung |
|---|---|
| Actor chính | Quản trị viên |
| Service | ai-service |
| Ưu tiên | S |
| Kích hoạt | Admin mở tab "AI" ở SCR-19 |
| Tiền điều kiện | Có role `ADMIN` |
| Hậu điều kiện | Cấu hình AI cập nhật; áp dụng cho job bắt đầu sau lúc lưu |

Dữ liệu cấu hình:

| Mục | Nội dung |
|---|---|
| Chế độ LLM `EXTERNAL_API` | Bật hay tắt; tên nhà cung cấp và model; trạng thái key (đã cấu hình hay chưa, theo BR-ADM-02) |
| Chế độ LLM `INTERNAL` | Bật hay tắt; địa chỉ model nội bộ, tên model |
| Model STT | Chọn trong các model đã cài trên máy STT (C16) |
| Phiên bản prompt | Chọn phiên bản đang dùng cho tóm tắt và trích xuất; prompt được sửa qua pull request trong `ai-service/app/prompts/`, không sửa trên giao diện |

Luồng chính:

1. SCR-19 hiện cấu hình hiện tại và trạng thái kết nối từng chế độ.
2. Admin sửa và bấm "Lưu".
3. ai-service kiểm cấu hình, gọi thử từng chế độ được bật bằng một yêu cầu nhỏ không chứa dữ liệu họp, lưu cấu hình, ghi nhật ký.
4. Desktop hiện kết quả gọi thử.

Luồng thay thế: tắt một chế độ LLM đang có nhóm dùng: desktop cảnh báo số nhóm bị ảnh hưởng. Cuộc họp đã chụp chế độ này sẽ lỗi `LLM_MODE_UNAVAILABLE` khi xử lý (UC-SUM-01, E2).

Ngoại lệ: gọi thử thất bại: vẫn lưu được nếu admin xác nhận, trạng thái chế độ hiện "Lỗi kết nối".

Quy tắc nghiệp vụ: BR-ADM-02 đến 04.

Màn hình: SCR-19.

---

## UC-ADM-03. Cấu hình ngưỡng giám sát mặc định và danh mục ứng dụng

| Mục | Nội dung |
|---|---|
| Actor chính | Quản trị viên |
| Service | focus-service |
| Ưu tiên | S |
| Kích hoạt | Admin mở tab "Giám sát" ở SCR-19 |
| Tiền điều kiện | Có role `ADMIN` |
| Hậu điều kiện | Ngưỡng các mức Nhẹ, Vừa, Chặt hoặc danh mục ứng dụng cập nhật; phiên bản danh mục tăng |

Luồng chính:

1. SCR-19 hiện ngưỡng của từng mức cho từng tín hiệu, và danh mục ứng dụng theo nhóm `MEETING` (luôn hợp lệ), `WORK`, `SOCIAL`, `VIDEO`, `GAME`, `OTHER`.
2. Mỗi mục trong danh mục có tên hiển thị, danh sách tên tiến trình và từ khóa tiêu đề cửa sổ dùng để nhận diện trên máy.
3. Admin sửa và bấm "Lưu".
4. focus-service lưu, tăng phiên bản danh mục, ghi nhật ký.
5. Desktop tải danh mục mới khi mở phiên giám sát kế tiếp (UC-FOCUS-02 bước 2).

Luồng thay thế: không có.

Ngoại lệ: ngưỡng không hợp lệ (mức Chặt dài hơn mức Vừa): `VALIDATION_ERROR` (400). Xóa mục đang được nhóm dùng làm ngoại lệ: được phép, ngoại lệ đó tự mất.

Quy tắc nghiệp vụ: BR-FOCUS-06, BR-ADM-03. Cuộc họp đã bắt đầu giữ ngưỡng đã khóa.

Màn hình: SCR-19.

---

## UC-ADM-04. Cấu hình thời gian lưu dữ liệu

| Mục | Nội dung |
|---|---|
| Actor chính | Quản trị viên |
| Service | ai-service (audio), focus-service (hạn giải trình) |
| Ưu tiên | S |
| Kích hoạt | Admin mở tab "Lưu trữ" ở SCR-19 |
| Tiền điều kiện | Có role `ADMIN` |
| Hậu điều kiện | Thời gian lưu audio, hạn giải trình, hạn xử lý giải trình cập nhật |

Dữ liệu cấu hình (C13):

| Mục | Mặc định | Khoảng cho phép |
|---|---|---|
| Lưu audio | 7 ngày | 0 đến 30 ngày; 0 nghĩa là xóa ngay khi job AI `COMPLETED` |
| Hạn giải trình | 7 ngày | 3 đến 14 ngày |
| Hạn chủ trì xử lý giải trình | 7 ngày | 3 đến 14 ngày |

Thời gian lưu phiên âm và biên bản do từng nhóm chọn (UC-TEAM-07), admin không sửa.

Hạn audio được chốt khi bắt đầu họp (UC-MEET-04, UC-MEET-06). Đổi hạn không ngắt cuộc họp LIVE hoặc PAUSED. Khi giảm hạn, những cuộc họp đã kết thúc có thể bị rút ngắn hạn lưu. Không kéo dài quá hạn đã chốt hoặc khôi phục audio hết hạn. Bản ghi cũ và file nhập không có hạn đã chốt tiếp tục theo chính sách hệ thống.

Luồng chính:

1. Admin sửa giá trị và bấm "Lưu".
2. Desktop xác nhận nếu giá trị giảm: dữ liệu cũ hơn hạn mới sẽ bị xóa ở lần chạy dọn dẹp kế tiếp.
3. ai-service cập nhật lifecycle rule của MinIO; focus-service cập nhật hạn cho báo cáo tạo sau lúc lưu. Cả hai ghi nhật ký.

Luồng thay thế: không có.

Ngoại lệ: giá trị ngoài khoảng: `VALIDATION_ERROR` (400).

Quy tắc nghiệp vụ: BR-ADM-03, BR-ADM-04, C07, C13.

Màn hình: SCR-19.

---

## UC-ADM-05. Xem thống kê sử dụng hệ thống

| Mục | Nội dung |
|---|---|
| Actor chính | Quản trị viên |
| Service | Mỗi service trả thống kê của mình qua `/api/v1/admin/<tài nguyên>/stats` (`users`, `teams`, `meetings`, `ai`, `tasks`); desktop gộp |
| Ưu tiên | C |
| Kích hoạt | Admin mở tab "Thống kê" ở SCR-19 |
| Tiền điều kiện | Có role `ADMIN` |
| Hậu điều kiện | Không thay đổi dữ liệu |

Luồng chính:

1. Admin chọn khoảng thời gian (7 ngày, 30 ngày, 90 ngày).
2. Desktop gọi song song auth, team, meeting, ai, task-service.
3. SCR-19 hiện: số người dùng mới, số nhóm, số cuộc họp theo trạng thái, tổng giờ audio đã phiên âm, số job AI lỗi theo lý do, số việc được tạo và tỉ lệ hoàn thành.

Luồng thay thế: một service không phản hồi thì ô của service đó hiện "Không tải được", các ô khác vẫn hiện.

Ngoại lệ: không phải admin: `FORBIDDEN` (403).

Quy tắc nghiệp vụ: BR-ADM-01. Thống kê chỉ gồm số đếm, không có tên nhóm hay nội dung.

Màn hình: SCR-19.
