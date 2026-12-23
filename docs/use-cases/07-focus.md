# Use case nhóm Tập trung

Phần phát hiện chạy trên desktop (focus engine). focus-service lưu chính sách của cuộc họp, phiên giám sát, cảnh báo, giải trình và báo cáo. Tín hiệu S1 đến S5 ở mục 5.3 SYSTEM-OVERVIEW. Máy trạng thái cảnh báo ở mục 9.5: `RAISED`, `ACKNOWLEDGED`, `DISPUTED`, `UPHELD`, `DISMISSED`.

Một cảnh báo "đang mở" là cảnh báo đã gửi lên nhưng tín hiệu chưa kết thúc (chưa có `ended_at`).

Quy tắc dùng chung của nhóm:

| Mã | Quy tắc |
|---|---|
| BR-FOCUS-01 | Ảnh camera dùng để giám sát, khung hình, tên cửa sổ, tiêu đề tab, tên tiến trình không rời máy người dùng. Server chỉ nhận loại tín hiệu, danh mục ứng dụng, thời điểm bắt đầu, kết thúc, độ tin cậy (P14). Hình người dùng tự bật trong cuộc gọi của MeetMate là luồng riêng, không dùng để giám sát (C18). |
| BR-FOCUS-02 | Mặc định chỉ bật S1 và S4. S2, S3 chạy khi cuộc họp có `cameraEnabled`. S5 chưa làm ở giai đoạn đầu (C05). |
| BR-FOCUS-03 | Trong lúc họp, chủ trì chỉ thấy số người đang có cảnh báo mở và số người đang được giám sát, không thấy tên (C06). |
| BR-FOCUS-04 | Báo cáo theo từng người chỉ có sau khi cuộc họp kết thúc, chỉ chủ trì xem được báo cáo của cả cuộc họp. Mỗi người tham gia xem được dữ liệu của chính mình (P15). |
| BR-FOCUS-05 | Hạn giải trình 7 ngày từ `focus.report-ready`, chủ trì xử lý giải trình trong 7 ngày tiếp theo. Hết cả hai hạn thì xóa cảnh báo, giải trình và báo cáo theo từng người, chỉ giữ số liệu không tên của cuộc họp (C13). |
| BR-FOCUS-06 | Ứng dụng họp (Meet, Zoom, Teams), MeetMate và ứng dụng trong danh sách ngoại lệ của nhóm không bao giờ tạo tín hiệu S1. Đang chia sẻ màn hình trong cuộc gọi của MeetMate thì S1 không chạy: mở ứng dụng nào là để cho mọi người xem. |
| BR-FOCUS-07 | Hệ thống chỉ nhắc và báo cáo. Không tự động phạt, chấm điểm hay báo lên ngoài nhóm. |
| BR-FOCUS-08 | Thời gian cuộc họp `PAUSED` và thời gian người tham gia tự tạm dừng giám sát không sinh tín hiệu. Thời gian tự tạm dừng được ghi vào báo cáo. |

---

## UC-FOCUS-01. Bật, tắt và cấu hình giám sát cho cuộc họp

| Mục | Nội dung |
|---|---|
| Actor chính | Chủ trì |
| Service | meeting-service (lưu khi lên lịch), focus-service (nhận khi bắt đầu) |
| Ưu tiên | M |
| Kích hoạt | Chủ trì mở phần "Giám sát tập trung" ở SCR-09 khi tạo hoặc sửa cuộc họp |
| Tiền điều kiện | Cuộc họp đang được tạo, hoặc `SCHEDULED` |
| Hậu điều kiện | Chính sách giám sát của cuộc họp được lưu; `termsVersion` đổi nếu chính sách đổi |

Dữ liệu vào:

| Trường | Giá trị |
|---|---|
| Bật giám sát | Có hoặc không; mặc định theo chính sách nhóm |
| Bật camera | Có hoặc không; mặc định không; chỉ bật được khi nhóm cho phép (UC-TEAM-06) |
| Mức ngưỡng | Nhẹ, Vừa, Chặt; mặc định theo chính sách nhóm; giá trị mức Vừa theo V14 |

Luồng chính:

1. SCR-09 hiện chính sách mặc định của nhóm và mô tả ngắn từng tín hiệu sẽ được bật.
2. Chủ trì chỉnh và lưu cùng cuộc họp (UC-MEET-01 hoặc UC-MEET-02).
3. meeting-service lưu chính sách vào cuộc họp và sinh lại `termsVersion` (BR-MEET-05).
4. Khi cuộc họp bắt đầu (UC-MEET-06), focus-service lưu bản khóa của chính sách vào `meeting_focus_policies`.

Luồng thay thế: tắt giám sát thì desktop không chạy focus engine cho cuộc họp này, điều khoản không có phần giám sát.

Ngoại lệ: như UC-MEET-01 E3 và UC-MEET-02 E2.

Quy tắc nghiệp vụ: BR-FOCUS-02, BR-MEET-04, BR-MEET-05.

Màn hình: SCR-09.

---

## UC-FOCUS-02. Theo dõi tín hiệu tập trung trên máy

| Mục | Nội dung |
|---|---|
| Actor chính | Desktop (focus engine) |
| Actor phụ | Người tham gia; hệ điều hành (cửa sổ foreground, thời gian rảnh tay, camera) |
| Service | focus-service (mở và đóng phiên giám sát) |
| Ưu tiên | M |
| Kích hoạt | Người tham gia `JOINED` vào cuộc họp `LIVE` có bật giám sát |
| Tiền điều kiện | Người tham gia đã đồng ý điều khoản hiện tại |
| Hậu điều kiện | Có `focus_sessions` cho người tham gia; focus engine chạy tới khi rời phòng hoặc cuộc họp kết thúc |

Luồng chính:

1. Desktop gọi focus-service mở phiên giám sát.
2. focus-service kiểm qua meeting-service: cuộc họp `LIVE`, người dùng `JOINED`, đã đồng ý. Service tạo `focus_sessions`, trả chính sách đã khóa và danh mục ứng dụng (phiên bản mới nhất).
3. Main process đọc cửa sổ foreground mỗi 2 giây, phân loại theo danh mục ứng dụng ngay trên máy (BR-FOCUS-06). Thời gian rảnh tay lấy từ `powerMonitor`.
4. Renderer theo dõi người dùng có đang nói không từ luồng mic (không cần server).
5. Nếu cuộc họp bật camera: Web Worker chạy MediaPipe Face Landmarker trên khung hình camera để biết có khuôn mặt không và hướng đầu. Khung hình bị bỏ ngay sau khi xử lý.
6. Focus engine gộp các tín hiệu S1 (ứng dụng ngoài cuộc họp), S2 (vắng mặt), S3 (không nhìn màn hình), S4 (không tương tác và không nói) theo thời gian liên tục.
7. Tín hiệu vượt ngưỡng nhắc thì chạy UC-FOCUS-03. Kéo dài tới ngưỡng cảnh báo thì chạy UC-FOCUS-04.
8. SCR-11 hiện cho chính người đó biểu tượng "Đang được giám sát" và danh sách tín hiệu đang bật.

Luồng thay thế:

- A1. Tự tạm dừng giám sát: người tham gia bấm "Tạm dừng giám sát" (ví dụ cần nghe điện thoại). Desktop báo focus-service mốc tạm dừng, focus engine ngừng đếm. Người đó không còn được tính trong số người đang được giám sát. Bấm "Tiếp tục" thì chạy lại từ bước 3.
- A2. Cuộc họp `PAUSED`: focus engine ngừng đếm tới khi cuộc họp `LIVE` lại (BR-FOCUS-08).
- A3. Rời phòng hoặc cuộc họp kết thúc: desktop đóng các cảnh báo đang mở (UC-FOCUS-04, A1), đóng phiên giám sát, tắt camera.
- A5. Ô "Camera của bạn": cuộc họp bật camera thì SCR-11 tự mở ô hình camera của chính người đó. Khoảng 1 giây sau khi không thấy mặt hoặc quay đi, viền ô chuyển đỏ và ghi lý do. Hình chỉ vẽ trên máy, không lưu, không gửi, người khác không thấy (BR-FOCUS-01). Bấm "Ẩn hình" thì ô bỏ hình, giám sát vẫn chạy. Họp trong MeetMate thì ô này tách với ô hình của cuộc gọi: tắt camera cuộc gọi chỉ ngừng gửi hình, giám sát vẫn chạy, và ô ghi rõ điều đó. Muốn ngừng thì bấm "Tạm dừng giám sát" (A1).

Ngoại lệ:

- E1. Không có quyền camera của hệ điều hành: S2, S3 không chạy. Desktop báo người dùng và báo focus-service trong phiên giám sát rằng camera không dùng được, để báo cáo ghi "Không có dữ liệu camera".
- E2. Không đọc được cửa sổ foreground: S1 không chạy, ghi tương tự E1.
- E3. Mất kết nối focus-service: focus engine vẫn chạy và nhắc riêng (UC-FOCUS-03); cảnh báo cần gửi được giữ trong hàng đợi trên máy và gửi khi nối lại.

Quy tắc nghiệp vụ: BR-FOCUS-01, BR-FOCUS-02, BR-FOCUS-06, BR-FOCUS-08.

Màn hình: SCR-11.

---

## UC-FOCUS-03. Nhắc riêng người đang làm việc riêng

| Mục | Nội dung |
|---|---|
| Actor chính | Desktop (focus engine) |
| Actor phụ | Người tham gia |
| Service | Không có (chạy trên máy) |
| Ưu tiên | M |
| Kích hoạt | Một tín hiệu kéo dài tới ngưỡng nhắc |
| Tiền điều kiện | Phiên giám sát đang chạy |
| Hậu điều kiện | Người tham gia thấy lời nhắc; server không nhận gì |

Luồng chính:

1. Focus engine phát hiện tín hiệu vượt ngưỡng nhắc.
2. Desktop hiện thông báo của Windows và thanh nhắc ở đầu app, thấy ở mọi màn hình, nội dung theo tín hiệu, ví dụ "Bạn đang mở ứng dụng ngoài cuộc họp. Quay lại cuộc họp nhé".
   Với S2, S3 lời nhắc và cảnh báo (UC-FOCUS-04) tới cùng lúc (V14): thanh có màu đỏ và nói rõ cảnh báo được ghi vào báo cáo.
3. Người tham gia quay lại (đổi sang ứng dụng họp, nhìn màn hình, thao tác). Tín hiệu kết thúc, bộ đếm về 0.

Luồng thay thế:

- A1. Người tham gia bấm "Tôi đang nghe" trên lời nhắc S4: bộ đếm S4 về 0. Thao tác này không tác dụng với S1, S2, S3.
- A2. Tắt âm thanh nhắc: người dùng tắt tiếng chuông nhắc trong cài đặt; lời nhắc vẫn hiện.

Ngoại lệ: không có.

Quy tắc nghiệp vụ: BR-FOCUS-01, BR-FOCUS-07.

Màn hình: SCR-11, thông báo của Windows.

---

## UC-FOCUS-04. Gửi cảnh báo khi vi phạm kéo dài, chủ trì thấy số người mất tập trung

| Mục | Nội dung |
|---|---|
| Actor chính | Desktop (focus engine) |
| Actor phụ | Chủ trì (xem số người) |
| Service | focus-service, notification-service |
| Ưu tiên | M |
| Kích hoạt | Tín hiệu kéo dài tới ngưỡng cảnh báo |
| Tiền điều kiện | Phiên giám sát đang chạy; cuộc họp `LIVE` |
| Hậu điều kiện | Có `focus_warnings` trạng thái `RAISED`; số người mất tập trung trên SCR-11 của chủ trì được cập nhật |

Luồng chính:

1. Focus engine sinh `clientEventId`, gửi cảnh báo: loại tín hiệu, danh mục ứng dụng (với S1), thời điểm bắt đầu tín hiệu, độ tin cậy.
2. focus-service kiểm phiên giám sát thuộc người gửi và đang mở, cuộc họp `LIVE`, tín hiệu được bật trong chính sách. Service tạo `focus_warnings` trạng thái `RAISED`, chưa có `ended_at`.
3. focus-service tính lại số người có ít nhất một cảnh báo mở và số người đang được giám sát, ghi outbox `focus.live-status`.
4. notification-service đẩy hai con số lên `/topic/meetings/{id}/focus`.
5. SCR-11 của chủ trì hiện "N trên M người đang mất tập trung".
6. Desktop người bị cảnh báo hiện "Cảnh báo đã được ghi nhận vào báo cáo cuộc họp".

Luồng thay thế:

- A1. Tín hiệu kết thúc: focus engine gửi thời điểm kết thúc cho cảnh báo đó. focus-service lưu `ended_at`, tính lại số người, ghi outbox `focus.live-status`. Cảnh báo do focus-service tự đóng lúc đóng phiên được báo lại một lần với mốc sớm hơn, trong thời hạn của A3.
- A2. Gửi lặp: cảnh báo cùng `clientEventId` trong cùng phiên được coi là một (UNIQUE), trả lại cảnh báo đã có.
- A3. Gửi muộn sau khi mất mạng (UC-FOCUS-02, E3): focus-service nhận cảnh báo có thời điểm nằm trong khoảng cuộc họp `LIVE`, kể cả khi cuộc họp vừa kết thúc tối đa 5 phút và phiên giám sát đã đóng theo cuộc họp. Chỉ cập nhật số người nếu cuộc họp còn `LIVE`; cuộc họp đã kết thúc thì tính lại báo cáo của người đó, không gửi lại `focus.report-ready`.

Ngoại lệ:

- E1. Phiên giám sát không thuộc người gửi hoặc đã đóng (trừ A3): `NOT_FOUND` (404).
- E2. Tín hiệu không được bật trong chính sách (ví dụ S2 khi tắt camera): `SIGNAL_NOT_ENABLED` (400).
- E3. Thời điểm nằm ngoài khoảng cuộc họp `LIVE`: `INVALID_STATE` (409).

Quy tắc nghiệp vụ: BR-FOCUS-01, BR-FOCUS-03.

Màn hình: SCR-11.

---

## UC-FOCUS-05. Xem báo cáo tập trung của cuộc họp

| Mục | Nội dung |
|---|---|
| Actor chính | Chủ trì |
| Service | focus-service, notification-service |
| Ưu tiên | M |
| Kích hoạt | focus-service nhận `meeting.ended`; chủ trì mở SCR-16 |
| Tiền điều kiện | Cuộc họp `ENDED`, có bật giám sát; báo cáo chưa bị xóa (BR-FOCUS-05) |
| Hậu điều kiện | Có `focus_reports`; phát `focus.report-ready` |

Luồng chính:

1. focus-service nhận `meeting.ended`, đóng các phiên giám sát và cảnh báo còn mở bằng `ended_at` của cuộc họp.
2. focus-service tổng hợp cho từng người: thời gian được giám sát, thời gian tự tạm dừng, số cảnh báo theo loại, tổng thời gian mất tập trung theo loại, tỉ lệ thời gian tập trung, ghi chú "Không có dữ liệu camera" nếu có.
3. focus-service lưu `focus_reports`, tính hạn giải trình, ghi outbox `focus.report-ready`.
4. notification-service báo chủ trì "Báo cáo tập trung đã sẵn sàng" và báo từng người có cảnh báo "Bạn có N cảnh báo, giải trình trước ngày ...".
5. Chủ trì mở SCR-16: bảng theo từng người, dòng thời gian cảnh báo trên trục thời gian cuộc họp, trạng thái giải trình.

Luồng thay thế:

- A1. Chủ trì bấm vào một người để xem chi tiết từng cảnh báo: loại, danh mục ứng dụng, giờ bắt đầu, thời lượng, trạng thái, nội dung giải trình nếu có.
- A2. Người không có cảnh báo nào vẫn có dòng trong bảng với tỉ lệ tập trung.

Ngoại lệ:

- E1. Không phải chủ trì: `FORBIDDEN` (403).
- E2. Đã hết hạn và dữ liệu bị xóa: `FOCUS_REPORT_EXPIRED` (410). SCR-16 chỉ hiện số liệu không tên.

Quy tắc nghiệp vụ: BR-FOCUS-04, BR-FOCUS-05, BR-FOCUS-08. Cảnh báo `DISMISSED` không tính vào số cảnh báo và thời gian mất tập trung.

Màn hình: SCR-16.

---

## UC-FOCUS-06. Xem dữ liệu giám sát của bản thân

| Mục | Nội dung |
|---|---|
| Actor chính | Người tham gia |
| Service | focus-service |
| Ưu tiên | M |
| Kích hoạt | Người dùng mở SCR-17, hoặc bấm thông báo cảnh báo |
| Tiền điều kiện | Người dùng có phiên giám sát trong cuộc họp; dữ liệu chưa bị xóa |
| Hậu điều kiện | Không thay đổi dữ liệu, trừ khi người dùng xác nhận cảnh báo (A1) |

Luồng chính:

1. SCR-17 liệt kê các cuộc họp người dùng từng được giám sát còn dữ liệu, kèm số cảnh báo và hạn giải trình.
2. Người dùng chọn một cuộc họp: thấy đúng phần báo cáo của mình như chủ trì thấy, gồm từng cảnh báo và trạng thái.

Luồng thay thế:

- A1. Xác nhận cảnh báo: người dùng bấm "Tôi xác nhận" ở một cảnh báo `RAISED`. Cảnh báo chuyển `ACKNOWLEDGED`.
- A2. Xem trong lúc họp: SCR-11 có mục "Cảnh báo của tôi" liệt kê cảnh báo đã gửi trong cuộc họp đang diễn ra.

Ngoại lệ: dữ liệu đã bị xóa: `FOCUS_REPORT_EXPIRED` (410).

Quy tắc nghiệp vụ: BR-FOCUS-04, BR-FOCUS-05.

Màn hình: SCR-17, SCR-11.

---

## UC-FOCUS-07. Giải trình một cảnh báo

| Mục | Nội dung |
|---|---|
| Actor chính | Người tham gia |
| Service | focus-service, notification-service |
| Ưu tiên | S |
| Kích hoạt | Người dùng bấm "Giải trình" ở một cảnh báo trên SCR-17 |
| Tiền điều kiện | Cảnh báo của chính người dùng, trạng thái `RAISED` hoặc `ACKNOWLEDGED`; còn hạn giải trình |
| Hậu điều kiện | Có `warning_disputes`; cảnh báo chuyển `DISPUTED`; chủ trì được báo |

Luồng chính:

1. Người dùng nhập lý do (10 đến 1000 ký tự), ví dụ "Em mở tài liệu thiết kế trên trình duyệt để trình bày".
2. focus-service kiểm cảnh báo thuộc người dùng, còn hạn, chưa có giải trình. Service lưu giải trình, chuyển cảnh báo sang `DISPUTED`, ghi outbox `focus.warning-disputed`.
3. notification-service báo chủ trì có giải trình mới cần xử lý.

Luồng thay thế: không có.

Ngoại lệ:

- E1. Hết hạn giải trình: `DISPUTE_WINDOW_CLOSED` (409).
- E2. Đã giải trình cảnh báo này: `DISPUTE_ALREADY_EXISTS` (409). Mỗi cảnh báo giải trình một lần.
- E3. Cảnh báo không thuộc người dùng: `NOT_FOUND` (404).

Quy tắc nghiệp vụ: BR-FOCUS-05.

Màn hình: SCR-17.

---

## UC-FOCUS-08. Xử lý giải trình

| Mục | Nội dung |
|---|---|
| Actor chính | Chủ trì |
| Service | focus-service, notification-service |
| Ưu tiên | S |
| Kích hoạt | Chủ trì mở giải trình ở SCR-16 |
| Tiền điều kiện | Cảnh báo `DISPUTED`; người thao tác là chủ trì; còn hạn xử lý |
| Hậu điều kiện | Cảnh báo chuyển `UPHELD` hoặc `DISMISSED`; phát `focus.dispute-resolved`; người giải trình được báo |

Luồng chính:

1. Chủ trì đọc chi tiết cảnh báo và lý do giải trình.
2. Chủ trì chọn "Giữ cảnh báo" hoặc "Bỏ cảnh báo", nhập phản hồi tùy chọn (tối đa 500 ký tự).
3. focus-service chuyển trạng thái, lưu phản hồi, cập nhật báo cáo nếu bỏ cảnh báo, ghi outbox `focus.dispute-resolved`.
4. notification-service báo người giải trình kết quả.

Luồng thay thế:

- A1. Hết hạn xử lý mà chủ trì chưa quyết định: cảnh báo không tính vào số liệu không tên giữ lại sau khi xóa (BR-FOCUS-05), giống `DISMISSED`.

Ngoại lệ: không phải chủ trì: `FORBIDDEN` (403). Hết hạn xử lý: `DISPUTE_REVIEW_CLOSED` (409). Cảnh báo không còn `DISPUTED`: `INVALID_STATE` (409).

Quy tắc nghiệp vụ: BR-FOCUS-05, BR-FOCUS-07.

Màn hình: SCR-16.
