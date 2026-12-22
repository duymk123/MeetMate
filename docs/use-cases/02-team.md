# Use case nhóm Nhóm

Service chính: team-service. Vai trò trong nhóm là `OWNER` (trưởng nhóm), `DEPUTY` (phó nhóm), `SECRETARY` (thư ký) và `MEMBER` (thành viên) theo C17, lưu ở `team_members.role`, không nằm trong JWT.

Quy tắc dùng chung của nhóm:

| Mã | Quy tắc |
|---|---|
| BR-TEAM-01 | Mỗi nhóm có đúng một `OWNER` tại mọi thời điểm. |
| BR-TEAM-02 | Số thành viên tối đa theo V04, tính cả `OWNER`. |
| BR-TEAM-03 | Lời mời và mã mời hiệu lực theo V05. Mỗi nhóm có tối đa một mã mời đang hiệu lực. |
| BR-TEAM-04 | Chỉ `OWNER` và `DEPUTY` sửa được thông tin nhóm, mời, xóa thành viên, đổi cài đặt nhóm. Trong tài liệu này, "trưởng nhóm" ở các thao tác đó gồm cả phó nhóm. |
| BR-TEAM-05 | Thành viên bị xóa hoặc tự rời nhóm mất quyền xem dữ liệu của nhóm ngay lập tức, kể cả cuộc họp cũ đã tham gia. Dữ liệu cá nhân của người đó (dữ liệu giám sát của mình) vẫn xem được tới khi bị xóa theo C13. |
| BR-TEAM-06 | Cài đặt nhóm (giám sát, chế độ LLM, thời gian lưu) chỉ áp dụng cho cuộc họp tạo sau lúc đổi. Cuộc họp đã tạo giữ giá trị đã chụp (C04, C05, C13). |
| BR-TEAM-07 | Chỉ `OWNER` gán vai trò và chuyển quyền trưởng nhóm. `DEPUTY` chỉ xóa được `SECRETARY` và `MEMBER`. `SECRETARY` không quản lý nhóm, chỉ quản lý công việc của nhóm (BR-TASK-02 đến BR-TASK-05). Người mới vào nhóm là `MEMBER`. |

---

## UC-TEAM-01. Tạo nhóm

| Mục | Nội dung |
|---|---|
| Actor chính | Người dùng |
| Service | team-service |
| Ưu tiên | M |
| Kích hoạt | Người dùng bấm "Tạo nhóm" ở SCR-05 |
| Tiền điều kiện | Đang đăng nhập |
| Hậu điều kiện | Có nhóm mới; người tạo là `OWNER`; `team_settings` và `team_focus_policies` được tạo từ giá trị mặc định của hệ thống |

Dữ liệu vào:

| Trường | Ràng buộc |
|---|---|
| Tên nhóm | Bắt buộc, 3 đến 100 ký tự |
| Mô tả | Tùy chọn, tối đa 500 ký tự |
| Múi giờ | Mặc định `Asia/Ho_Chi_Minh`; chọn từ danh sách IANA |

Luồng chính:

1. Người dùng nhập thông tin và bấm "Tạo".
2. team-service tạo `teams`, thêm người tạo vào `team_members` với vai trò `OWNER`.
3. team-service tạo `team_settings` (chế độ LLM `EXTERNAL_API`, phiên âm 90 ngày, biên bản không tự xóa) và `team_focus_policies` (giám sát bật, camera tắt, mức Vừa) theo C04, C05, C13.
4. Desktop mở SCR-06 của nhóm mới và gợi ý mời thành viên.

Luồng thay thế: không có.

Ngoại lệ:

- E1. Dữ liệu sai: `VALIDATION_ERROR` (400).

Quy tắc nghiệp vụ: BR-TEAM-01. Tên nhóm không cần duy nhất.

Màn hình: SCR-05, SCR-06.

---

## UC-TEAM-02. Mời thành viên qua email hoặc mã mời

| Mục | Nội dung |
|---|---|
| Actor chính | Trưởng nhóm |
| Actor phụ | SMTP (qua notification-service) |
| Service | team-service, notification-service |
| Ưu tiên | M |
| Kích hoạt | Trưởng nhóm bấm "Mời" ở SCR-06 |
| Tiền điều kiện | Người thao tác là `OWNER` hoặc `DEPUTY`; nhóm chưa đủ V04 |
| Hậu điều kiện | Có lời mời `PENDING` hoặc mã mời mới; phát `team.member-invited` cho lời mời email |

Dữ liệu vào: một hoặc nhiều email (tối đa 20 email một lần), hoặc thao tác tạo mã mời.

Luồng chính (mời qua email):

1. Trưởng nhóm nhập danh sách email và bấm "Gửi lời mời".
2. team-service bỏ email trùng, bỏ email đã là thành viên, tạo `team_invitations` trạng thái `PENDING` cho từng email còn lại.
3. team-service ghi outbox `team.member-invited` cho mỗi lời mời.
4. notification-service gửi email mời. Nếu email đã có tài khoản, người đó nhận thêm thông báo trong app.
5. Desktop hiện danh sách lời mời đang chờ, kèm kết quả từng email (đã mời, đã là thành viên, trùng).

Luồng thay thế:

- A1. Tạo mã mời: trưởng nhóm bấm "Tạo mã mời". team-service sinh mã 8 ký tự, mã cũ (nếu có) mất hiệu lực. Desktop hiện mã và nút sao chép.
- A2. Thu hồi lời mời: trưởng nhóm bấm "Thu hồi" ở một lời mời `PENDING`, lời mời chuyển `REVOKED`.
- A3. Thu hồi mã mời: trưởng nhóm bấm "Tắt mã mời", mã mất hiệu lực.
- A4. Gửi lại lời mời: lời mời `PENDING` hoặc `EXPIRED` được gia hạn thêm 7 ngày và gửi lại email.

Ngoại lệ:

- E1. Không phải `OWNER` hoặc `DEPUTY`: `FORBIDDEN` (403).
- E2. Số thành viên cộng số lời mời đang chờ vượt V04: `TEAM_MEMBER_LIMIT_REACHED` (409). Không tạo lời mời nào trong lần gửi đó.
- E3. Email sai định dạng: `VALIDATION_ERROR` với danh sách email sai.

Quy tắc nghiệp vụ: BR-TEAM-02 đến 04.

Màn hình: SCR-06.

---

## UC-TEAM-03. Tham gia nhóm bằng lời mời

| Mục | Nội dung |
|---|---|
| Actor chính | Người dùng |
| Service | team-service, notification-service |
| Ưu tiên | M |
| Kích hoạt | Người dùng bấm "Chấp nhận" ở lời mời trên SCR-05, hoặc bấm "Tham gia bằng mã" |
| Tiền điều kiện | Đang đăng nhập; với lời mời email, email tài khoản trùng email được mời |
| Hậu điều kiện | Người dùng là `MEMBER` của nhóm; lời mời chuyển `ACCEPTED`; phát `team.member-joined` |

Luồng chính (lời mời email):

1. SCR-05 hiện các lời mời `PENDING` gửi tới email của người dùng.
2. Người dùng bấm "Chấp nhận".
3. team-service kiểm lời mời còn hạn, nhóm chưa đủ V04, thêm `team_members` vai trò `MEMBER`, chuyển lời mời `ACCEPTED`, ghi outbox `team.member-joined`.
4. notification-service báo trưởng nhóm có thành viên mới.
5. Desktop mở SCR-06 của nhóm.

Luồng thay thế:

- A1. Tham gia bằng mã: người dùng nhập mã mời. team-service tìm nhóm theo mã còn hiệu lực, rồi làm tiếp bước 3.
- A2. Từ chối lời mời (bước 2): lời mời chuyển `DECLINED`, trưởng nhóm thấy trạng thái này ở SCR-06.

Ngoại lệ:

- E1. Lời mời hoặc mã hết hạn, đã thu hồi: `INVITATION_EXPIRED` (410).
- E2. Mã không tồn tại: `INVITATION_NOT_FOUND` (404).
- E3. Đã là thành viên: `ALREADY_TEAM_MEMBER` (409).
- E4. Nhóm đã đủ người: `TEAM_MEMBER_LIMIT_REACHED` (409).
- E5. Nhập sai mã quá 10 lần trong 10 phút: `RATE_LIMITED` (429).

Quy tắc nghiệp vụ: BR-TEAM-02, BR-TEAM-03. Lời mời email chỉ chấp nhận được bởi đúng email đó.

Màn hình: SCR-05, SCR-06.

---

## UC-TEAM-04. Quản lý thành viên

| Mục | Nội dung |
|---|---|
| Actor chính | Trưởng nhóm |
| Service | team-service; meeting-service và task-service nhận sự kiện |
| Ưu tiên | S |
| Kích hoạt | Trưởng nhóm chọn một thành viên ở SCR-06 |
| Tiền điều kiện | Người thao tác là `OWNER` hoặc `DEPUTY` |
| Hậu điều kiện | Thành viên bị xóa (phát `team.member-removed`), hoặc vai trò của thành viên đổi, hoặc quyền `OWNER` được chuyển sang người khác |

Luồng chính (xóa thành viên):

1. Trưởng nhóm chọn thành viên và bấm "Xóa khỏi nhóm".
2. Desktop hiện xác nhận, nêu hậu quả: người đó mất quyền xem dữ liệu nhóm, các việc đang giao cho người đó sẽ không còn người phụ trách.
3. Trưởng nhóm xác nhận.
4. team-service xóa `team_members`, ghi outbox `team.member-removed`.
5. task-service bỏ người phụ trách ở các việc chưa `DONE` của người đó trong nhóm, ghi lịch sử. meeting-service bỏ người đó khỏi danh sách mời của các cuộc họp `SCHEDULED`, `LIVE`, `PAUSED` của nhóm. Người đó là chủ trì thì cuộc họp `SCHEDULED` bị hủy, cuộc họp đang diễn ra kết thúc (UC-MEET-09 A3).
6. notification-service báo người bị xóa và báo trưởng nhóm danh sách việc vừa mất người phụ trách.

Luồng thay thế:

- A1. Chuyển quyền trưởng nhóm: trưởng nhóm chọn một người khác trong nhóm và bấm "Chuyển quyền trưởng nhóm", xác nhận. team-service đổi vai trò hai người trong một transaction: người được chọn thành `OWNER`, người cũ thành `MEMBER`.
- A2. Đổi vai trò: trưởng nhóm chọn "Phó nhóm", "Thư ký" hoặc "Thành viên" ở ô vai trò cạnh tên một người. team-service đổi `team_members.role`. Quyền mới có hiệu lực từ request tiếp theo của người đó; không phát sự kiện. Màn hình của người đó cập nhật khi tải lại dữ liệu nhóm.

Ngoại lệ:

- E1. Không phải `OWNER` hoặc `DEPUTY`; phó nhóm xóa trưởng nhóm hoặc phó nhóm khác; người không phải `OWNER` đổi vai trò hay chuyển quyền: `FORBIDDEN` (403).
- E2. Tự xóa chính mình: `CANNOT_REMOVE_SELF` (409). Trưởng nhóm muốn rời thì chuyển quyền trước (UC-TEAM-05).
- E3. Người được chọn không còn trong nhóm: `NOT_FOUND` (404).
- E4. Người bị xóa đang ở trong cuộc họp `LIVE` của nhóm: vẫn xóa được. meeting-service ngắt người đó khỏi cuộc họp; ai-service từ chối luồng audio tiếp theo của họ.
- E5. Trưởng nhóm đổi vai trò của chính mình, hoặc gán `OWNER` bằng thao tác đổi vai trò: `VALIDATION_ERROR` (400).

Quy tắc nghiệp vụ: BR-TEAM-01, BR-TEAM-04, BR-TEAM-05, BR-TEAM-07.

Màn hình: SCR-06.

---

## UC-TEAM-05. Rời nhóm

| Mục | Nội dung |
|---|---|
| Actor chính | Thành viên |
| Service | team-service |
| Ưu tiên | S |
| Kích hoạt | Thành viên bấm "Rời nhóm" ở SCR-06 |
| Tiền điều kiện | Người thao tác là thành viên của nhóm, không phải `OWNER` |
| Hậu điều kiện | Như UC-TEAM-04 luồng chính, phát `team.member-removed` với lý do `LEFT` |

Luồng chính:

1. Thành viên bấm "Rời nhóm", desktop hiện xác nhận và hậu quả như UC-TEAM-04 bước 2.
2. Thành viên xác nhận.
3. team-service làm như UC-TEAM-04 bước 4 đến 6, lý do `LEFT`.
4. Desktop quay về SCR-05.

Luồng thay thế: không có.

Ngoại lệ:

- E1. Người thao tác là `OWNER`: `OWNER_CANNOT_LEAVE` (409). Desktop gợi ý chuyển quyền trước. Giai đoạn đầu chưa có chức năng giải tán nhóm.

Quy tắc nghiệp vụ: BR-TEAM-01, BR-TEAM-05.

Màn hình: SCR-06.

---

## UC-TEAM-06. Đặt chính sách giám sát mặc định và ngoại lệ ứng dụng của nhóm

| Mục | Nội dung |
|---|---|
| Actor chính | Trưởng nhóm |
| Service | team-service |
| Ưu tiên | S |
| Kích hoạt | Trưởng nhóm mở tab "Giám sát" ở SCR-07 |
| Tiền điều kiện | Người thao tác là `OWNER` hoặc `DEPUTY` |
| Hậu điều kiện | `team_focus_policies` và `team_app_exceptions` cập nhật; cuộc họp tạo sau đó lấy giá trị mới làm mặc định |

Dữ liệu vào:

| Trường | Ràng buộc |
|---|---|
| Bật giám sát mặc định | Có hoặc không, mặc định có |
| Cho phép chủ trì bật camera | Có hoặc không, mặc định có. Tắt thì chủ trì không bật được camera ở cuộc họp của nhóm |
| Mức ngưỡng mặc định | Nhẹ, Vừa, Chặt. Mức Vừa theo V14; với S1, S4 mức Nhẹ nhân đôi thời gian, Chặt giảm một nửa |
| Ngoại lệ ứng dụng | Danh sách ứng dụng hoặc danh mục được coi là hợp lệ trong cuộc họp của nhóm, chọn từ danh mục admin quản lý (UC-ADM-03); tối đa 50 mục |

Luồng chính:

1. Desktop hiện chính sách hiện tại và danh mục ứng dụng của hệ thống.
2. Trưởng nhóm sửa và bấm "Lưu".
3. team-service lưu theo `version`.
4. Desktop báo đã lưu và nhắc rằng thay đổi chỉ áp dụng cho cuộc họp tạo sau này.

Luồng thay thế: không có.

Ngoại lệ:

- E1. Không phải `OWNER` hoặc `DEPUTY`: `FORBIDDEN` (403).
- E2. Mục ngoại lệ không có trong danh mục hệ thống: `UNKNOWN_APP_CATEGORY` (400).
- E3. Sửa đồng thời: `CONCURRENT_UPDATE` (409).

Quy tắc nghiệp vụ: BR-TEAM-04, BR-TEAM-06, C05.

Màn hình: SCR-07.

---

## UC-TEAM-07. Chọn chế độ LLM và thời gian lưu của nhóm

| Mục | Nội dung |
|---|---|
| Actor chính | Trưởng nhóm |
| Service | team-service |
| Ưu tiên | S |
| Kích hoạt | Trưởng nhóm mở tab "AI và lưu trữ" ở SCR-07 |
| Tiền điều kiện | Người thao tác là `OWNER` hoặc `DEPUTY` |
| Hậu điều kiện | `team_settings` cập nhật |

Dữ liệu vào:

| Trường | Giá trị cho phép |
|---|---|
| Chế độ LLM | `EXTERNAL_API` hoặc `INTERNAL`; chỉ hiện chế độ admin đã cấu hình (UC-ADM-02) |
| Thời gian lưu phiên âm | 30, 90, 180, 365 ngày (C13) |
| Thời gian lưu biên bản | 180 ngày, 365 ngày, không tự xóa (C13) |

Luồng chính:

1. Desktop hiện giá trị hiện tại. Cạnh chế độ `EXTERNAL_API` có dòng giải thích: nội dung phiên âm được gửi tới nhà cung cấp LLM bên ngoài để tóm tắt.
2. Trưởng nhóm chọn giá trị mới và bấm "Lưu".
3. Nếu giảm thời gian lưu, desktop hiện xác nhận: cuộc họp mới sẽ bị xóa phiên âm hoặc biên bản sớm hơn.
4. team-service lưu theo `version`.

Luồng thay thế: không có.

Ngoại lệ:

- E1. Không phải `OWNER` hoặc `DEPUTY`: `FORBIDDEN` (403).
- E2. Chế độ LLM chưa được admin cấu hình: `LLM_MODE_UNAVAILABLE` (409).
- E3. Giá trị ngoài danh sách: `VALIDATION_ERROR` (400).

Quy tắc nghiệp vụ: BR-TEAM-04, BR-TEAM-06, C04, C13.

Màn hình: SCR-07.
