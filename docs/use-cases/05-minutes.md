# Use case nhóm Biên bản

ai-service tạo tóm tắt; meeting-service sở hữu biên bản (`minutes`) và các phiên bản (`minutes_versions`). Máy trạng thái biên bản ở mục 9.3 SYSTEM-OVERVIEW: `DRAFT`, `PUBLISHED`. Job xử lý AI ở mục 9.2.

Cấu trúc nội dung một phiên bản biên bản:

| Phần | Nội dung |
|---|---|
| `overview` | Đoạn tóm tắt chung, tối đa 1000 ký tự |
| `topics` | Danh sách chủ đề đã bàn: tiêu đề, các ý chính, id đoạn phiên âm làm bằng chứng |
| `decisions` | Quyết định đã chốt: nội dung, id đoạn phiên âm |
| `openIssues` | Vấn đề còn mở: nội dung, người được nhắc tới (nếu có) |
| `actionItemIds` | Id các công việc liên quan, do task-service quản lý |

Quy tắc dùng chung của nhóm:

| Mã | Quy tắc |
|---|---|
| BR-SUM-01 | Mọi ý trong `topics` và `decisions` do AI tạo phải có ít nhất một id đoạn phiên âm làm bằng chứng. Ý không có bằng chứng bị loại trước khi lưu. |
| BR-SUM-02 | Biên bản AI tạo luôn bắt đầu ở `DRAFT`. Chỉ chủ trì phát hành được. |
| BR-SUM-03 | Mỗi lần lưu tạo một phiên bản mới, đánh số tăng dần, ghi nguồn `AI` hoặc `HOST`. Phiên bản cũ không bị sửa. |
| BR-SUM-04 | Người xem theo V10: bản nháp cho người được mời vào cuộc họp, bản đã phát hành cho mọi thành viên nhóm. |
| BR-SUM-05 | Giao diện gắn nhãn "Do AI tạo" cho phiên bản nguồn `AI` chưa được chủ trì sửa (NFR-10). |
| BR-SUM-06 | ai-service gọi LLM theo chế độ đã chụp vào cuộc họp (C04), không theo cài đặt nhóm lúc xử lý. |
| BR-SUM-07 | ai-service không log prompt và câu trả lời của LLM có nội dung họp (P13). |

---

## UC-SUM-01. Tự động tạo tóm tắt sau họp

| Mục | Nội dung |
|---|---|
| Actor chính | Hệ thống (ai-service) |
| Actor phụ | Dịch vụ LLM; chủ trì nhận kết quả |
| Service | ai-service, meeting-service, notification-service |
| Ưu tiên | M |
| Kích hoạt | ai-service nhận `meeting.ended` |
| Tiền điều kiện | Cuộc họp `ENDED`; có audio hoặc phiên âm |
| Hậu điều kiện | Job `COMPLETED`; meeting-service có biên bản `DRAFT` phiên bản 1 nguồn `AI`; chủ trì nhận thông báo. Hoặc job `FAILED` và phát `processing.failed` |

Luồng chính:

1. ai-service nhận `meeting.ended`, tạo `processing_jobs` theo `meetingId` trạng thái `PENDING`. Nếu đã có job cho cuộc họp này, bỏ qua message (P9).
2. Nếu còn audio chưa phiên âm (A7 của UC-TRANS-01, hoặc cuộc họp `IMPORT`), job chuyển `TRANSCRIBING` và phiên âm nốt. Với `HOST_LOOPBACK`, `ROOM`, `IMPORT`, ai-service chạy tách người nói trên toàn bộ audio.
3. Job chuyển `SUMMARIZING`. ai-service ghép các đoạn theo thời gian, bỏ đoạn `DUPLICATE`, bỏ từ đệm ("ờ", "à") khỏi bản đưa vào prompt.
4. ai-service dựng prompt gồm: tiêu đề, chương trình họp, danh sách người tham gia với tên hiển thị, bookmark, ngày họp và múi giờ nhóm, phiên âm có id từng đoạn.
5. ai-service gọi LLM theo chế độ đã chụp (BR-SUM-06), yêu cầu trả JSON theo schema biên bản.
6. ai-service kiểm JSON theo schema, kiểm mọi id đoạn được nhắc tới có thật, loại ý không có bằng chứng (BR-SUM-01).
7. ai-service lưu `ai_results`, ghi outbox `summary.generated` cùng transaction, chuyển job sang `EXTRACTING` để chạy UC-TASK-01.
8. meeting-service nhận `summary.generated`, tạo `minutes` trạng thái `DRAFT` và phiên bản 1 nguồn `AI`.
9. notification-service báo chủ trì "Biên bản nháp đã sẵn sàng".

Luồng thay thế:

- A1. Cuộc họp dài (bước 5): phiên âm vượt giới hạn ngữ cảnh của model thì ai-service chia thành các phần theo thời gian. LLM tóm tắt từng phần trước, sau đó gộp các bản tóm tắt phần thành biên bản cuối.
- A2. Nội dung quá ít (bước 3): phiên âm dưới V12 thì ai-service không gọi LLM, phát `processing.failed` với lý do `INSUFFICIENT_CONTENT`. meeting-service tạo biên bản `DRAFT` rỗng để chủ trì tự viết (UC-SUM-03).
- A3. LLM trả JSON sai schema (bước 6): ai-service gọi lại một lần, kèm thông báo lỗi schema. Vẫn sai thì coi như E1.

Ngoại lệ:

- E1. LLM lỗi tạm thời (timeout, quá tải, lỗi 5xx): job thử lại tối đa 3 lần, backoff tăng dần. Hết lượt thì job `FAILED`, ghi outbox `processing.failed` lý do `LLM_UNAVAILABLE`. meeting-service ghi trạng thái xử lý lỗi; chủ trì nhận thông báo kèm nút "Tạo lại" (UC-SUM-04).
- E2. Chế độ LLM không còn được admin cấu hình: job `FAILED` lý do `LLM_MODE_UNAVAILABLE`.
- E3. STT lỗi ở bước 2: job `FAILED` lý do `TRANSCRIPTION_FAILED`.
- E4. ai-service khởi động lại giữa chừng: job ở trạng thái dở được chạy lại từ bước đầu của trạng thái đó; message cũ không tạo job mới.

Quy tắc nghiệp vụ: BR-SUM-01, BR-SUM-02, BR-SUM-06, BR-SUM-07.

Màn hình: thông báo ở SCR-18; trạng thái xử lý ở SCR-08.

---

## UC-SUM-02. Xem biên bản

| Mục | Nội dung |
|---|---|
| Actor chính | Người tham gia; thành viên nhóm với bản đã phát hành |
| Service | meeting-service |
| Ưu tiên | M |
| Kích hoạt | Người dùng mở "Biên bản" của cuộc họp ở SCR-08 hoặc từ thông báo |
| Tiền điều kiện | Có quyền xem theo BR-SUM-04 |
| Hậu điều kiện | Không thay đổi dữ liệu |

Luồng chính:

1. Desktop gọi meeting-service lấy biên bản.
2. meeting-service trả phiên bản phù hợp với người xem: người được mời thấy phiên bản mới nhất; thành viên khác chỉ thấy phiên bản đã phát hành gần nhất.
3. SCR-13 hiện các phần của biên bản. Mỗi ý có biểu tượng bằng chứng; bấm vào thì mở SCR-12 tại đoạn đó (UC-TRANS-02, A2).
4. Phần "Công việc" hiện các việc của cuộc họp lấy từ task-service, kèm trạng thái.

Luồng thay thế:

- A1. Xem lịch sử phiên bản: người được mời mở danh sách phiên bản (số, nguồn, người sửa, thời điểm) và xem từng phiên bản.
- A2. Đang xử lý: job AI chưa xong thì SCR-13 hiện tiến độ theo trạng thái job.
- A3. Xử lý lỗi: hiện lý do lỗi; chủ trì thấy nút "Tạo lại".

Ngoại lệ:

- E1. Không có quyền: `NOT_FOUND` (404).
- E2. Biên bản đã bị xóa theo thời gian lưu: `MINUTES_EXPIRED` (410).
- E3. Bằng chứng trỏ tới phiên âm đã bị xóa: biểu tượng bằng chứng tắt, hiện "Phiên âm đã hết thời gian lưu".

Quy tắc nghiệp vụ: BR-SUM-04, BR-SUM-05.

Màn hình: SCR-13.

---

## UC-SUM-03. Chỉnh sửa biên bản

| Mục | Nội dung |
|---|---|
| Actor chính | Chủ trì |
| Service | meeting-service |
| Ưu tiên | M |
| Kích hoạt | Chủ trì bấm "Sửa" ở SCR-13 |
| Tiền điều kiện | Biên bản `DRAFT` (hoặc mở lại theo A2); người thao tác là chủ trì |
| Hậu điều kiện | Có phiên bản mới nguồn `HOST` |

Luồng chính:

1. SCR-13 chuyển sang chế độ sửa theo từng phần: sửa đoạn tóm tắt chung; thêm, sửa, xóa, sắp xếp chủ đề, quyết định, vấn đề còn mở.
2. Chủ trì bấm "Lưu".
3. meeting-service kiểm phiên bản gốc lúc mở sửa vẫn là phiên bản mới nhất, kiểm giới hạn độ dài, lưu phiên bản mới nguồn `HOST`.
4. Desktop thoát chế độ sửa, nhãn "Do AI tạo" bị bỏ.

Luồng thay thế:

- A1. Tự lưu nháp cục bộ: trong lúc sửa, desktop lưu nội dung đang gõ vào bộ nhớ máy mỗi 30 giây để không mất khi app bị tắt. Đây chưa phải phiên bản trên server.
- A2. Mở lại biên bản đã phát hành: chủ trì bấm "Mở lại để sửa". Biên bản chuyển `DRAFT`, thành viên nhóm không được mời vẫn thấy phiên bản đã phát hành gần nhất tới khi phát hành lại.
- A3. Biên bản rỗng (A2 của UC-SUM-01): chủ trì viết từ đầu theo cùng cấu trúc. Ý do chủ trì viết không bắt buộc có bằng chứng.

Ngoại lệ:

- E1. Không phải chủ trì: `FORBIDDEN` (403).
- E2. Có phiên bản mới hơn được tạo trong lúc sửa (ví dụ AI vừa tạo lại): `CONCURRENT_UPDATE` (409). Desktop hiện hai bản để chủ trì chọn giữ phần nào.
- E3. Vượt giới hạn độ dài: `VALIDATION_ERROR` (400).

Quy tắc nghiệp vụ: BR-SUM-03.

Màn hình: SCR-13.

---

## UC-SUM-04. Tạo lại tóm tắt

| Mục | Nội dung |
|---|---|
| Actor chính | Chủ trì |
| Service | meeting-service, ai-service, task-service |
| Ưu tiên | S |
| Kích hoạt | Chủ trì bấm "Tạo lại bằng AI" ở SCR-13 |
| Tiền điều kiện | Cuộc họp `ENDED`; phiên âm chưa bị xóa; chưa vượt V11; không có job đang chạy cho cuộc họp |
| Hậu điều kiện | Có phiên bản biên bản mới nguồn `AI`; phiên bản đã phát hành không đổi |

Luồng chính:

1. Chủ trì bấm "Tạo lại bằng AI". Desktop hỏi có trích xuất lại công việc không (mặc định không). Cuộc họp chưa có biên bản nào thì mặc định có, vì lượt xử lý đầu hỏng trước khi trích xuất công việc.
2. meeting-service kiểm điều kiện, gọi ai-service `POST /internal/meetings/{id}/reprocess` kèm lựa chọn.
3. ai-service đưa job về `PENDING` và chạy lại UC-SUM-01 từ bước 3, dùng phiên âm đã sửa và tên người nói đã gán (UC-TRANS-04).
4. meeting-service nhận `summary.generated`, lưu thành phiên bản mới. Biên bản đang `PUBLISHED` thì vẫn giữ `PUBLISHED`, phiên bản mới là bản nháp chờ phát hành lại.

Luồng thay thế:

- A1. Có trích xuất lại công việc (bước 1): ai-service chạy lại UC-TASK-01. task-service thay các việc còn `SUGGESTED` của cuộc họp bằng danh sách mới. Việc đã được duyệt (`OPEN` trở đi) hoặc đã bị loại (`REJECTED`) giữ nguyên, ai-service đưa danh sách này vào prompt để không gợi ý trùng.

Ngoại lệ:

- E1. Vượt V11: `REPROCESS_LIMIT_REACHED` (409).
- E2. Đang có job chạy: `PROCESSING_IN_PROGRESS` (409).
- E3. Phiên âm đã bị xóa: `TRANSCRIPT_EXPIRED` (410).
- E4. ai-service không phản hồi: `AI_SERVICE_UNAVAILABLE` (503). Không tính vào V11.

Quy tắc nghiệp vụ: BR-SUM-03, BR-SUM-06.

Màn hình: SCR-13.

---

## UC-SUM-05. Phát hành biên bản

| Mục | Nội dung |
|---|---|
| Actor chính | Chủ trì |
| Service | meeting-service, notification-service |
| Ưu tiên | M |
| Kích hoạt | Chủ trì bấm "Phát hành" ở SCR-13 |
| Tiền điều kiện | Biên bản `DRAFT`; người thao tác là chủ trì |
| Hậu điều kiện | Biên bản `PUBLISHED`; ghi phiên bản được phát hành, người và thời điểm phát hành; phát `minutes.published` |

Luồng chính:

1. Chủ trì bấm "Phát hành".
2. Desktop kiểm task-service: nếu còn việc `SUGGESTED` chưa duyệt, hiện cảnh báo "Còn N việc chưa duyệt, việc chưa duyệt sẽ không được giao" kèm nút mở SCR-14.
3. Chủ trì xác nhận phát hành.
4. meeting-service chuyển biên bản sang `PUBLISHED`, gắn phiên bản mới nhất là bản phát hành, ghi outbox `minutes.published`.
5. notification-service gửi thông báo trong app và email cho mọi thành viên nhóm. Email có tóm tắt chung, các quyết định và link mở biên bản trên desktop.

Luồng thay thế:

- A1. Phát hành lại sau khi mở lại (UC-SUM-03, A2): như luồng chính. Thông báo ghi "Biên bản đã được cập nhật".

Ngoại lệ:

- E1. Không phải chủ trì: `FORBIDDEN` (403).
- E2. Biên bản đã `PUBLISHED` và không có phiên bản mới: `INVALID_STATE` (409).
- E3. Biên bản rỗng (mọi phần đều trống): `MINUTES_EMPTY` (400).
- E4. task-service không phản hồi ở bước 2: desktop bỏ qua cảnh báo và cho phát hành.

Quy tắc nghiệp vụ: BR-SUM-02, BR-SUM-04.

Màn hình: SCR-13, SCR-14.

---

## UC-SUM-06. Xuất biên bản ra Markdown, DOCX, PDF

| Mục | Nội dung |
|---|---|
| Actor chính | Người có quyền xem biên bản |
| Service | meeting-service |
| Ưu tiên | S |
| Kích hoạt | Người dùng bấm "Xuất" ở SCR-13 và chọn định dạng |
| Tiền điều kiện | Có quyền xem; với người không được mời, biên bản phải có phiên bản đã phát hành |
| Hậu điều kiện | File được lưu vào máy người dùng |

Luồng chính:

1. Người dùng chọn định dạng Markdown, DOCX hoặc PDF.
2. meeting-service dựng file từ phiên bản người đó đang xem: tiêu đề, nhóm, thời gian, chủ trì, danh sách người tham gia, chương trình, tóm tắt chung, chủ đề, quyết định, vấn đề còn mở, bảng công việc (tên việc, người phụ trách, hạn, trạng thái lúc xuất).
3. Desktop mở hộp thoại lưu file của Windows, tên mặc định `<ngày>-<tiêu đề>.<đuôi>`.

Luồng thay thế:

- A1. Xuất bản nháp: chủ trì xuất được bản `DRAFT`; file có dòng "Bản nháp, chưa phát hành" ở đầu.
- A2. Kèm phiên âm (tùy chọn, chỉ người được mời): thêm phụ lục phiên âm nếu phiên âm chưa bị xóa.

Ngoại lệ: không có quyền: `NOT_FOUND` (404). Dựng file lỗi: `EXPORT_FAILED` (500), desktop cho thử lại.

Quy tắc nghiệp vụ: BR-SUM-04. File xuất có nhãn "Do AI tạo" nếu phiên bản chưa được chủ trì sửa.

Màn hình: SCR-13.

---

## UC-SUM-07. Hỏi đáp về nội dung cuộc họp dựa trên phiên âm

| Mục | Nội dung |
|---|---|
| Actor chính | Người tham gia |
| Actor phụ | Dịch vụ LLM |
| Service | ai-service |
| Ưu tiên | C |
| Kích hoạt | Người dùng mở SCR-21 từ một cuộc họp `ENDED` |
| Tiền điều kiện | Có quyền xem phiên âm (BR-TRANS-03); phiên âm chưa bị xóa; chưa vượt V15 |
| Hậu điều kiện | Không lưu câu hỏi và câu trả lời (V15) |

Luồng chính:

1. Người dùng gõ câu hỏi (5 đến 500 ký tự), ví dụ "Nhóm đã chốt deadline demo là ngày nào?".
2. ai-service tìm các đoạn phiên âm liên quan nhất tới câu hỏi.
3. ai-service gọi LLM theo chế độ đã chụp vào cuộc họp, chỉ đưa vào các đoạn tìm được, yêu cầu trả lời dựa trên đoạn đó và nêu id đoạn làm nguồn.
4. Desktop hiện câu trả lời kèm link tới từng đoạn nguồn. Câu trả lời có nhãn "Do AI tạo".

Luồng thay thế: không tìm được đoạn liên quan thì ai-service trả "Không tìm thấy nội dung này trong cuộc họp" mà không gọi LLM.

Ngoại lệ: vượt V15: `RATE_LIMITED` (429). LLM lỗi: `LLM_UNAVAILABLE` (503).

Quy tắc nghiệp vụ: BR-SUM-06, BR-SUM-07.

Màn hình: SCR-21.
