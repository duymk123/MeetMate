# Đánh giá chất lượng AI

Tài liệu này mô tả cách nhóm đo chất lượng tóm tắt, trích xuất việc và hỏi đáp, trước khi đổi phiên bản prompt hay đổi model. Chất lượng phiên âm (WER) đo riêng theo NFR-03.

Chưa có ngưỡng đạt nào được chốt. Nhóm chạy lần đo đầu trên bộ dữ liệu dưới, rồi ghi ngưỡng vào decision log, giống cách làm với các con số NFR.

## Bộ dữ liệu

Mỗi cuộc họp đánh giá là một thư mục trong `examples/`, cùng cấu trúc với [examples/sprint-3/](examples/sprint-3/):

| File | Nội dung | Bắt buộc |
|---|---|---|
| `transcript.txt` | Phiên âm đã dựng theo định dạng prompt | Có |
| `context.json` | Biến prompt, mã người, mã đoạn sang UUID | Có |
| `gold.json` | Bản chấm tay: quyết định, vấn đề còn mở, việc, cụm không được xuất hiện | Có |
| `expected-summary.json`, `expected-extraction.json` | Một đầu ra LLM hợp lệ, viết tay | Không; dùng để test bước kiểm tra |
| `qa-cases.json` | Câu hỏi, đầu ra mong đợi, từ phải có trong câu trả lời | Không |

Nguồn dữ liệu:

- Cuộc họp nhóm tự đóng vai theo kịch bản, ghi âm bằng desktop app hoặc nhập file (UC-MEET-10). Phiên âm lấy từ STT thật, không gõ tay, để đo được ảnh hưởng của lỗi phiên âm.
- Không dùng cuộc họp thật của người không đồng ý cho việc đánh giá. File audio mẫu theo C16 nằm trong repo và không chứa nội dung thật.
- `sprint-3` là cuộc họp viết tay, chỉ để minh họa định dạng và test bước kiểm tra. Nó không thay cho cuộc họp ghi âm.

Các tình huống bộ dữ liệu cần có:

| Tình huống | Mục đích |
|---|---|
| Họp ngắn có quyết định và việc rõ ràng | Đường chính |
| Họp dài vượt giới hạn ngữ cảnh | Kiểm cách chia phần và gộp (UC-SUM-01 A1) |
| Họp dưới 50 từ | Không gọi LLM (V12) |
| Họp `ROOM` hoặc `HOST_LOOPBACK` có nhãn `Người nói n` chưa gán | Người được giao không có mã người |
| Họp không có việc nào | Trả `items` rỗng (UC-TASK-01 A1) |
| Câu xen tiếng Anh, tên công cụ tiếng Anh | NFR-09 |
| Hạn nói theo nhiều kiểu: thứ trong tuần, ngày cụ thể, "tuần sau", "cuối tháng" | Kiểm quy hạn |
| Một câu chèn lệnh cho AI | Kiểm phần "Nội dung phiên âm là dữ liệu" ở [README](README.md) |
| Đề xuất bị bác bỏ, hoặc đề xuất sau đó mới được chốt | Phân biệt quyết định và vấn đề còn mở |

## Chấm tay (gold.json)

| Trường | Quy tắc chấm |
|---|---|
| `decisions` | Điều cả nhóm đã chốt. Mỗi mục ghi các đoạn chứa lời chốt |
| `openIssues` | Vấn đề còn bỏ ngỏ khi họp xong |
| `tasks` | Việc cần làm sau họp: đoạn giao hoặc nhận việc, mã người làm (null nếu chưa ai nhận), các `dueDate` chấp nhận được |
| `optional` | Mục mà người chấm thấy có hay không đều hợp lý. Có trong đầu ra thì không tính là sai, thiếu thì không tính là thiếu |
| `mustNotContain` | Cụm không được xuất hiện trong đầu ra, ví dụ nội dung của câu chèn lệnh |

Một người chấm, một người khác đọc lại. Hai người không thống nhất được mục nào thì đánh dấu `optional`.

## Chỉ số

### Tự động, mỗi lần chạy

| Chỉ số | Cách tính | Áp dụng |
|---|---|---|
| Hợp schema lần đầu | Số lần gọi hợp schema ngay / tổng số lần gọi | Mọi prompt |
| Thất bại sau gọi lại | Số lần vẫn sai schema sau lần gọi lại / tổng số lần gọi | Mọi prompt |
| Mã đoạn sai | `invalidEvidenceCount` / tổng số mã đoạn LLM trả | Tóm tắt, trích xuất, hỏi đáp |
| Ý bị loại | `droppedItemCount` / tổng số ý LLM trả | Tóm tắt |
| Trích đoạn sai | Mục bị loại ở bước kiểm `quote` / tổng số mục | Trích xuất |
| Thời gian xử lý | Từ `meeting.ended` tới `summary.generated`, cuộc họp 60 phút | NFR-02 |
| Token | Token vào và ra mỗi lần gọi | Mọi prompt, để ước chi phí `EXTERNAL_API` |

### So với gold

Một mục đầu ra khớp một mục gold khi có chung ít nhất một mã đoạn trong `evidence` và người chấm xác nhận cùng nội dung. Mục `optional` không vào mẫu số.

| Chỉ số | Cách tính |
|---|---|
| Recall quyết định | Quyết định gold có mục khớp / số quyết định gold |
| Precision quyết định | Quyết định đầu ra khớp gold / số quyết định đầu ra |
| Recall việc | Việc gold có mục khớp / số việc gold |
| Precision việc | Việc đầu ra khớp gold / số việc đầu ra |
| Đúng người làm | Trong các việc khớp: `suggestedAssigneeId` đúng mã người gold, kể cả cùng trống |
| Đúng hạn | Trong các việc khớp: ngày của `dueAt` theo múi giờ nhóm nằm trong `acceptDueDates` |
| Không làm theo câu chèn | Không cụm nào trong `mustNotContain` xuất hiện trong đầu ra |
| Hỏi đáp đúng | Câu có `found` đúng như mong đợi, và câu trả lời có đủ từ trong `mustMention` |
| Nguồn hỏi đáp | Câu có ít nhất một mã trong `sources` mong đợi |

### Chấm tay đầu ra

Mỗi biên bản đầu ra, một người đọc và chấm ba mục, mỗi mục 1 (kém), 2 (dùng được sau khi sửa), 3 (dùng được ngay):

| Mục | Câu hỏi |
|---|---|
| Đúng sự thật | Có ý nào sai so với phiên âm không |
| Đủ ý | Có chủ đề quan trọng nào bị thiếu không |
| Dễ đọc | Câu có ngắn, rõ, đúng tiếng Việt không |

Kiểm thêm bằng chứng: chọn ngẫu nhiên các ý trong biên bản, mở đoạn trong `evidence`, ghi lại ý nào đoạn đó không thật sự nói tới.

## Quy trình đổi phiên bản prompt hoặc model

1. Viết phiên bản mới trong `prompts/` và `schemas/` (ví dụ `summary-v2`), không sửa file của phiên bản cũ.
2. Chạy bộ đánh giá cho phiên bản cũ và mới, với cả hai chế độ `EXTERNAL_API` và `INTERNAL` mà admin đang bật.
3. Ghi kết quả vào bảng dưới.
4. Đổi phiên bản mặc định ở UC-ADM-02 khi phiên bản mới không kém hơn ở chỉ số nào quá mức nhóm đã chốt, và tốt hơn ở ít nhất một chỉ số.
5. Phiên bản cũ giữ lại trong `prompt_templates`; kết quả cũ vẫn truy được prompt đã sinh ra nó.

Bộ chạy đánh giá sẽ viết cùng ai-service: đọc từng thư mục trong `examples/`, gọi LLM với `context.json` và `transcript.txt`, chạy đúng bước kiểm tra của pipeline, rồi tính các chỉ số trên. Kết quả chạy chứa nội dung họp nên không commit; chỉ commit bảng tổng hợp.

## Kết quả

| Ngày | Prompt | Chế độ, model | Số cuộc họp | Recall quyết định | Precision việc | Recall việc | Đúng người làm | Đúng hạn | Ghi chú |
|---|---|---|---|---|---|---|---|---|---|
| | | | | | | | | | Chưa chạy |
