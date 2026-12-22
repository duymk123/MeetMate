# Use case nhóm Công việc

ai-service trích xuất; task-service sở hữu công việc (`tasks`), nguồn gốc (`task_sources`) và lịch sử (`task_history`). Máy trạng thái ở mục 9.4 SYSTEM-OVERVIEW: `SUGGESTED`, `OPEN`, `IN_PROGRESS`, `DONE`, `REJECTED`, `CANCELLED`. "Quá hạn" được suy ra, không lưu.

Trường của một công việc:

| Trường | Ràng buộc |
|---|---|
| Tiêu đề | 3 đến 200 ký tự |
| Mô tả | Tối đa 2000 ký tự |
| Nhóm | Bắt buộc |
| Cuộc họp nguồn | Có nếu việc do AI trích xuất hoặc tạo từ màn hình cuộc họp |
| Người phụ trách | Một thành viên nhóm, hoặc để trống |
| Hạn | Ngày giờ, tùy chọn |
| Mức ưu tiên | `LOW`, `MEDIUM` (mặc định), `HIGH` |

Quy tắc dùng chung của nhóm:

"Người quản lý việc" là trưởng nhóm, phó nhóm và thư ký của nhóm (C17).

| Mã | Quy tắc |
|---|---|
| BR-TASK-01 | Người phụ trách phải là thành viên hiện tại của nhóm. task-service kiểm qua team-service mỗi lần gán. |
| BR-TASK-02 | Sửa tiêu đề, mô tả, người phụ trách, hạn, ưu tiên: người quản lý việc, chủ trì của cuộc họp nguồn, người tạo việc thủ công. |
| BR-TASK-03 | Cập nhật trạng thái: người phụ trách, người quản lý việc, chủ trì của cuộc họp nguồn. |
| BR-TASK-04 | Hủy việc: người quản lý việc, chủ trì của cuộc họp nguồn, người tạo việc thủ công. |
| BR-TASK-05 | Thành viên nhóm xem được mọi việc của nhóm trừ việc `SUGGESTED` và `REJECTED`. Việc `SUGGESTED` và `REJECTED` chỉ chủ trì cuộc họp nguồn và người quản lý việc xem được. |
| BR-TASK-06 | Mọi thay đổi trường hoặc trạng thái ghi vào `task_history`: người thay đổi, giá trị cũ, giá trị mới, thời điểm. |
| BR-TASK-07 | Mỗi lần người phụ trách đổi (kể cả gán lần đầu) phát `task.assigned`. Mỗi lần trạng thái đổi phát `task.status-changed`. |

---

## UC-TASK-01. Tự động trích xuất công việc từ cuộc họp

| Mục | Nội dung |
|---|---|
| Actor chính | Hệ thống (ai-service) |
| Actor phụ | Dịch vụ LLM |
| Service | ai-service, task-service, team-service (kiểm thành viên), notification-service |
| Ưu tiên | M |
| Kích hoạt | Job xử lý của UC-SUM-01 chuyển sang `EXTRACTING` |
| Tiền điều kiện | Phiên âm đã đủ |
| Hậu điều kiện | task-service có các việc `SUGGESTED` của cuộc họp kèm `task_sources`; job `COMPLETED` |

Luồng chính:

1. ai-service dựng prompt trích xuất gồm: phiên âm có id đoạn, danh sách người tham gia và tên hiển thị, ngày họp và múi giờ nhóm, chương trình họp.
2. ai-service gọi LLM theo chế độ đã chụp, yêu cầu trả JSON danh sách việc: tiêu đề, mô tả, tên người được giao như được nhắc trong phiên âm, hạn như được nói, id đoạn làm bằng chứng, trích đoạn nguyên văn, độ tin cậy.
3. ai-service kiểm kết quả:
   - Loại mục không có id đoạn hoặc trích đoạn không có trong đoạn đó.
   - Ánh xạ tên người được giao sang người tham gia theo tên hiển thị. Không khớp hoặc khớp nhiều người thì để trống.
   - Quy hạn tương đối ("thứ Sáu tuần sau", "cuối tháng") ra ngày tuyệt đối theo ngày họp và múi giờ nhóm. Không quy được thì để trống và giữ câu gốc trong mô tả.
   - Gộp mục trùng nội dung. Giữ tối đa 30 mục, ưu tiên độ tin cậy cao.
4. ai-service lưu kết quả, ghi outbox `actionitems.extracted` cùng transaction, chuyển job sang `COMPLETED`.
5. task-service nhận message. Với mỗi mục: kiểm người phụ trách gợi ý còn trong nhóm (BR-TASK-01, không khớp thì để trống), tạo `tasks` trạng thái `SUGGESTED` và `task_sources` (cuộc họp, id đoạn, trích đoạn, độ tin cậy).
6. task-service ghi outbox `tasks.suggested` (meetingId, số việc gợi ý). notification-service báo chủ trì "Có N việc gợi ý chờ duyệt".

Luồng thay thế:

- A1. Không có việc nào: ai-service vẫn phát `actionitems.extracted` với danh sách rỗng. task-service không tạo gì, chủ trì không nhận thông báo về việc.
- A2. Nhận lặp message (bước 5): task-service dedup theo `messageId`; không tạo việc hai lần.
- A3. Trích xuất lại (UC-SUM-04, A1): task-service thay các việc còn `SUGGESTED` của cuộc họp bằng danh sách mới, việc đã duyệt hoặc đã loại giữ nguyên.

Ngoại lệ:

- E1. LLM lỗi: như E1 của UC-SUM-01. Biên bản đã có vẫn giữ; job `FAILED` lý do `EXTRACTION_FAILED`, chủ trì tạo lại được (UC-SUM-04, A1).
- E2. team-service không phản hồi ở bước 5: task-service thử lại message theo cơ chế retry của consumer; hết lượt thì đưa vào DLQ.

Quy tắc nghiệp vụ: BR-SUM-06, BR-SUM-07, BR-TASK-01. Trích đoạn lưu trong `task_sources.quote` nên vẫn còn khi phiên âm bị xóa (C13).

Màn hình: SCR-14 (kết quả), SCR-18 (thông báo).

---

## UC-TASK-02. Duyệt công việc gợi ý

| Mục | Nội dung |
|---|---|
| Actor chính | Chủ trì |
| Service | task-service, team-service, notification-service |
| Ưu tiên | M |
| Kích hoạt | Chủ trì mở SCR-14 từ thông báo hoặc từ SCR-13 |
| Tiền điều kiện | Cuộc họp có việc `SUGGESTED`; người thao tác là chủ trì cuộc họp nguồn (hoặc người quản lý việc) |
| Hậu điều kiện | Mỗi việc được duyệt chuyển `OPEN`; việc bị loại chuyển `REJECTED`; người phụ trách được báo |

Luồng chính:

1. SCR-14 liệt kê việc gợi ý: tiêu đề, mô tả, người phụ trách gợi ý, hạn gợi ý, độ tin cậy, trích đoạn kèm nút nghe hoặc mở phiên âm.
2. Với từng việc, chủ trì chọn "Chấp nhận", sửa trước rồi chấp nhận, hoặc "Loại bỏ".
3. Chủ trì bấm "Lưu các lựa chọn".
4. task-service xử lý từng việc: kiểm người phụ trách (BR-TASK-01), chuyển `SUGGESTED` sang `OPEN` hoặc `REJECTED`, ghi lịch sử, ghi outbox `task.assigned` cho việc có người phụ trách.
5. notification-service báo từng người phụ trách: tên việc, hạn, cuộc họp nguồn.
6. SCR-14 hiện kết quả từng việc; việc lỗi được giữ lại để sửa.

Luồng thay thế:

- A1. Chấp nhận tất cả: chủ trì bấm "Chấp nhận tất cả". Áp dụng cho các việc chưa được chọn.
- A2. Việc không có người phụ trách: chủ trì chấp nhận được; việc ở `OPEN` không có người phụ trách và hiện trong danh sách "Chưa giao" của nhóm.
- A3. Thêm việc AI bỏ sót: chủ trì bấm "Thêm việc" và làm UC-TASK-03 với cuộc họp nguồn là cuộc họp này.

Ngoại lệ:

- E1. Không phải chủ trì hoặc người quản lý việc: `FORBIDDEN` (403).
- E2. Người phụ trách không còn trong nhóm: `ASSIGNEE_NOT_TEAM_MEMBER` (400) cho việc đó; các việc khác vẫn được xử lý.
- E3. Việc không còn `SUGGESTED` (đã được người khác duyệt): `INVALID_STATE` (409) cho việc đó.

Quy tắc nghiệp vụ: BR-TASK-01, BR-TASK-05 đến 07.

Màn hình: SCR-14.

---

## UC-TASK-03. Tạo công việc thủ công

| Mục | Nội dung |
|---|---|
| Actor chính | Thành viên |
| Service | task-service, team-service |
| Ưu tiên | S |
| Kích hoạt | Người dùng bấm "Thêm việc" ở SCR-15 hoặc SCR-14 |
| Tiền điều kiện | Người tạo là thành viên nhóm |
| Hậu điều kiện | Việc mới trạng thái `OPEN`; phát `task.assigned` nếu có người phụ trách |

Luồng chính:

1. Người dùng nhập các trường của công việc và bấm "Tạo".
2. task-service kiểm người tạo là thành viên, kiểm người phụ trách (BR-TASK-01), tạo `tasks` trạng thái `OPEN`, ghi lịch sử, ghi outbox `task.assigned` nếu có người phụ trách.
3. Desktop mở chi tiết việc.

Luồng thay thế: tạo từ cuộc họp (A3 của UC-TASK-02): việc có cuộc họp nguồn, không có `task_sources` của AI.

Ngoại lệ: dữ liệu sai: `VALIDATION_ERROR`; người phụ trách không trong nhóm: `ASSIGNEE_NOT_TEAM_MEMBER` (400). Gửi lặp có cùng `Idempotency-Key` trả lại việc đã tạo.

Quy tắc nghiệp vụ: BR-TASK-01, BR-TASK-06, BR-TASK-07.

Màn hình: SCR-15.

---

## UC-TASK-04. Giao việc, đổi người phụ trách, đổi hạn

| Mục | Nội dung |
|---|---|
| Actor chính | Chủ trì của cuộc họp nguồn, người quản lý việc, người tạo việc |
| Service | task-service, team-service, notification-service |
| Ưu tiên | M |
| Kích hoạt | Người dùng bấm "Sửa" ở chi tiết việc |
| Tiền điều kiện | Việc ở `OPEN` hoặc `IN_PROGRESS`; người thao tác có quyền theo BR-TASK-02 |
| Hậu điều kiện | Việc cập nhật; lịch sử ghi lại; người phụ trách cũ và mới được báo |

Luồng chính:

1. Người dùng sửa người phụ trách, hạn, tiêu đề, mô tả hoặc ưu tiên, bấm "Lưu".
2. task-service kiểm quyền, kiểm `version`, kiểm người phụ trách mới (BR-TASK-01), cập nhật, ghi lịch sử.
3. Nếu người phụ trách đổi, task-service ghi outbox `task.assigned` (gồm người cũ và người mới). Nếu hạn đổi, cờ đã nhắc hạn được đặt lại để UC-TASK-07 nhắc theo hạn mới.
4. notification-service báo người phụ trách mới "Bạn được giao việc" và người cũ "Việc đã được chuyển cho người khác".

Luồng thay thế: bỏ người phụ trách (để trống) được phép; việc chuyển vào danh sách "Chưa giao".

Ngoại lệ: không có quyền: `FORBIDDEN` (403). Việc `DONE`, `CANCELLED`: `INVALID_STATE` (409). Sửa đồng thời: `CONCURRENT_UPDATE` (409).

Quy tắc nghiệp vụ: BR-TASK-01, BR-TASK-02, BR-TASK-06, BR-TASK-07.

Màn hình: SCR-15.

---

## UC-TASK-05. Cập nhật trạng thái công việc

| Mục | Nội dung |
|---|---|
| Actor chính | Người phụ trách |
| Actor phụ | Người quản lý việc, chủ trì cuộc họp nguồn |
| Service | task-service, notification-service |
| Ưu tiên | M |
| Kích hoạt | Người dùng đổi trạng thái ở chi tiết việc, hoặc kéo thẻ giữa các cột Kanban |
| Tiền điều kiện | Có quyền theo BR-TASK-03 (hủy theo BR-TASK-04); chuyển trạng thái hợp lệ theo mục 9.4 SYSTEM-OVERVIEW |
| Hậu điều kiện | Trạng thái mới; lịch sử ghi lại; phát `task.status-changed` |

Luồng chính:

1. Người phụ trách chọn trạng thái mới: `OPEN` sang `IN_PROGRESS`, `IN_PROGRESS` sang `DONE`.
2. task-service kiểm quyền và chuyển trạng thái bằng cập nhật có điều kiện trạng thái cũ, ghi lịch sử, ghi outbox `task.status-changed`.
3. notification-service báo chủ trì cuộc họp nguồn (hoặc người tạo) khi việc chuyển `DONE`.

Luồng thay thế:

- A1. Mở lại: `DONE` sang `IN_PROGRESS`, kèm lý do tùy chọn.
- A2. Hủy: người có quyền theo BR-TASK-04 chọn "Hủy việc", nhập lý do tùy chọn. Việc chuyển `CANCELLED`, người phụ trách được báo.
- A3. Ghi chú tiến độ: người phụ trách thêm ghi chú (tối đa 1000 ký tự) vào lịch sử mà không đổi trạng thái.

Ngoại lệ:

- E1. Không có quyền: `FORBIDDEN` (403).
- E2. Chuyển không có trong máy trạng thái (ví dụ `OPEN` sang `DONE` thẳng, hoặc đổi từ `CANCELLED`, `REJECTED`): `INVALID_TRANSITION` (409). Kanban chỉ cho thả thẻ vào cột hợp lệ; việc làm xong nhanh thì người phụ trách bấm "Bắt đầu" rồi "Hoàn thành".
- E3. Trạng thái đã bị người khác đổi: `CONCURRENT_UPDATE` (409).

Quy tắc nghiệp vụ: BR-TASK-03, BR-TASK-04, BR-TASK-06, BR-TASK-07.

Màn hình: SCR-15.

---

## UC-TASK-06. Xem công việc của tôi và của nhóm

| Mục | Nội dung |
|---|---|
| Actor chính | Thành viên |
| Service | task-service |
| Ưu tiên | M |
| Kích hoạt | Người dùng mở SCR-15 |
| Tiền điều kiện | Đang đăng nhập |
| Hậu điều kiện | Không thay đổi dữ liệu |

Luồng chính:

1. SCR-15 mở tab "Việc của tôi": mọi việc người dùng phụ trách ở mọi nhóm, trạng thái `OPEN` và `IN_PROGRESS`, sắp theo hạn tăng dần (việc không có hạn xếp cuối).
2. Mỗi việc hiện tiêu đề, nhóm, hạn, ưu tiên, trạng thái, nhãn "Quá hạn" nếu `dueAt` đã qua.
3. Người dùng bấm một việc để xem chi tiết: trường, lịch sử, nguồn gốc (UC-TASK-08).

Luồng thay thế:

- A1. Tab "Việc của nhóm": chọn nhóm; xem dạng danh sách hoặc Kanban với các cột `OPEN`, `IN_PROGRESS`, `DONE`.
- A2. Lọc theo trạng thái, người phụ trách (gồm "Chưa giao"), cuộc họp nguồn, hạn (quá hạn, trong 7 ngày tới), ưu tiên. Tìm theo tiêu đề.
- A3. Tab "Chờ duyệt" (chủ trì và người quản lý việc): các việc `SUGGESTED` theo cuộc họp, mở SCR-14.

Ngoại lệ: không có ngoại lệ riêng.

Quy tắc nghiệp vụ: BR-TASK-05.

Màn hình: SCR-15.

---

## UC-TASK-07. Nhắc hạn và báo quá hạn

| Mục | Nội dung |
|---|---|
| Actor chính | Scheduler của task-service |
| Service | task-service, notification-service |
| Ưu tiên | S |
| Kích hoạt | Scheduler chạy mỗi 15 phút |
| Tiền điều kiện | Việc ở `OPEN` hoặc `IN_PROGRESS`, có hạn và có người phụ trách |
| Hậu điều kiện | Mỗi việc nhận tối đa một lần nhắc gần hạn và một lần báo quá hạn cho mỗi giá trị hạn (V13) |

Luồng chính:

1. Scheduler tìm việc còn tối đa 24 giờ tới hạn và chưa nhắc gần hạn.
2. Với từng việc, trong một transaction: đặt cờ đã nhắc, ghi outbox `task.due-soon`.
3. Scheduler tìm việc đã qua hạn và chưa báo quá hạn, đặt cờ và ghi outbox `task.overdue`.
4. notification-service gửi thông báo trong app và email cho người phụ trách. Với `task.overdue`, báo thêm cho chủ trì cuộc họp nguồn hoặc người tạo.

Luồng thay thế:

- A1. Hạn bị đổi (UC-TASK-04): cờ được đặt lại, việc được nhắc theo hạn mới.
- A2. Việc tạo khi đã còn dưới 24 giờ tới hạn: nhắc ở lần chạy kế tiếp.

Ngoại lệ: Kafka lỗi: outbox giữ message và gửi lại sau (P8).

Quy tắc nghiệp vụ: V13.

Màn hình: SCR-18.

---

## UC-TASK-08. Xem nguồn gốc công việc

| Mục | Nội dung |
|---|---|
| Actor chính | Thành viên |
| Service | task-service, ai-service |
| Ưu tiên | S |
| Kích hoạt | Người dùng mở phần "Nguồn gốc" ở chi tiết việc |
| Tiền điều kiện | Có quyền xem việc (BR-TASK-05) |
| Hậu điều kiện | Không thay đổi dữ liệu |

Luồng chính:

1. Chi tiết việc hiện cuộc họp nguồn (tiêu đề, ngày), trích đoạn nguyên văn, người nói, mốc thời gian, độ tin cậy, nhãn "Do AI trích xuất".
2. Người dùng bấm "Mở trong phiên âm" để mở SCR-12 tại đoạn đó (UC-TRANS-02, A2).

Luồng thay thế: việc tạo thủ công không có trích đoạn, chỉ hiện cuộc họp nguồn nếu có.

Ngoại lệ:

- E1. Người dùng không được xem phiên âm (không được mời vào cuộc họp nguồn): ẩn nút mở phiên âm; trích đoạn vẫn hiện vì đã lưu trong việc.
- E2. Phiên âm đã bị xóa: ẩn nút mở phiên âm, hiện "Phiên âm đã hết thời gian lưu".

Quy tắc nghiệp vụ: BR-TASK-05, BR-TRANS-03.

Màn hình: SCR-15.
