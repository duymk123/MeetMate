# Trích xuất công việc (extraction-v1)

Use case: UC-TASK-01, UC-SUM-04 A1. Đầu ra đi vào `actionitems.extracted`; task-service tạo việc `SUGGESTED` và `task_sources`.

| Mục | File |
|---|---|
| Prompt system | [prompts/extraction-v1.system.txt](prompts/extraction-v1.system.txt) |
| Prompt user | [prompts/extraction-v1.user.txt](prompts/extraction-v1.user.txt) |
| Schema đầu ra | [schemas/extraction-output.schema.json](schemas/extraction-output.schema.json) |
| Ví dụ | [examples/sprint-3/expected-extraction.json](examples/sprint-3/expected-extraction.json) |

## Đầu vào

Dùng cùng bảng mã đoạn, mã người, cách bỏ từ đệm như [summary.md](summary.md). Thêm:

| Biến | Quy tắc |
|---|---|
| `{{calendar}}` | 21 ngày bắt đầu từ ngày họp theo múi giờ nhóm, mỗi dòng ngày và thứ. LLM tra bảng này thay vì tự tính thứ, vì model hay tính sai thứ trong tuần |
| `{{existingTasks}}` | Lần đầu là `(không có)`. Trích xuất lại: việc của cuộc họp ở trạng thái `OPEN`, `IN_PROGRESS`, `DONE`, `REJECTED`, `CANCELLED`, lấy qua task-service `/internal/tasks?meetingId=` |

Cuộc họp dài chia phần như tóm tắt. Mỗi phần chạy prompt trích xuất riêng, rồi gộp ở bước kiểm tra (bước 7 dưới). Không có prompt gộp riêng cho trích xuất.

## Kiểm tra đầu ra

| Bước | Quy tắc |
|---|---|
| 1 | Kiểm schema. Sai thì gọi lại một lần như tóm tắt |
| 2 | Bỏ mã đoạn không có trong bảng mã. Mục không còn `evidence` thì bỏ |
| 3 | `quote` phải nằm trong văn bản của một đoạn thuộc `evidence`, so sau khi chuẩn hóa Unicode NFC, gộp khoảng trắng, bỏ dấu câu ở hai đầu, không phân biệt hoa thường. Không có thì bỏ mục. `quote` lưu là chuỗi cắt ra từ văn bản đoạn, không phải chuỗi LLM trả |
| 4 | Người được giao: `assignee` hợp lệ trong bảng mã người thì dùng, trừ khi `assigneeName` có giá trị và không khớp tên hiển thị của người đó. Không dùng được thì so `assigneeName` với tên hiển thị mọi người tham gia; khớp đúng một người thì dùng, còn lại để trống (UC-TASK-01 bước 3) |
| 5 | Hạn: `dueDate` phải là ngày hợp lệ, không trước ngày họp và không quá một năm sau ngày họp. Giờ là `dueTime`, không có thì 17:00. Ghép ngày giờ theo múi giờ nhóm rồi đổi sang UTC thành `dueAt`. Không hợp lệ thì `dueAt` để trống |
| 6 | `originalDueText` là `dueText` khi có, kể cả khi đã quy ra `dueAt`, để người duyệt so được câu gốc |
| 7 | Gộp mục trùng: cùng tiêu đề sau chuẩn hóa, hoặc cùng người được giao và có chung đoạn bằng chứng. Giữ mục có `confidence` cao hơn, hợp hai danh sách `evidence` |
| 8 | Trích xuất lại: bỏ mục có tiêu đề sau chuẩn hóa trùng một việc trong `{{existingTasks}}` |
| 9 | Giữ tối đa 30 mục có `confidence` cao nhất, rồi xếp theo thời gian của đoạn bằng chứng đầu tiên |
| 10 | Dựng mục của `actionitems.extracted`: `itemKey` là `item-<số thứ tự>`; `segmentIds` từ `evidence`; `startMs`, `speakerName` lấy từ đoạn chứa `quote`; `suggestedAssigneeId`, `suggestedAssigneeName` từ bước 4 |

Giờ mặc định 17:00 lấy theo ví dụ trong Kafka contract (`dueAt` 10:00 UTC là 17:00 giờ Việt Nam). Đây là đề xuất, nhóm có thể đổi qua cấu hình `EXTRACTION_DEFAULT_DUE_TIME`.

task-service còn kiểm người được gợi ý vẫn thuộc nhóm (BR-TASK-01) khi nhận message. ai-service không gọi team-service ở bước này.

## Quy hạn theo ví dụ

Ngày họp thứ Ba 15/12/2026, múi giờ `Asia/Ho_Chi_Minh`:

| Câu nói | `dueDate` LLM nên trả | `dueAt` sau kiểm tra |
|---|---|---|
| trước thứ Năm | 2026-12-17 | 2026-12-17T10:00:00Z |
| trước tối thứ Tư | 2026-12-16 | 2026-12-16T10:00:00Z |
| thứ Sáu tuần sau | 2026-12-25 | 2026-12-25T10:00:00Z |
| trước 9 giờ sáng thứ Sáu | 2026-12-18, `dueTime` 09:00 | 2026-12-18T02:00:00Z |
| trong tuần này | null | trống, `originalDueText` giữ câu gốc |
| sớm nhất có thể | null | trống |

"Trước tối thứ Tư" cho 17:00 vì câu không nói giờ cụ thể. Người duyệt sửa được hạn ở UC-TASK-02.

## Độ tin cậy

`confidence` do LLM tự chấm, chưa được hiệu chỉnh. Desktop dùng nó để xếp thứ tự và tô nhạt mục thấp ở SCR-14, không dùng để tự động bỏ mục. Bộ đánh giá đo xem mục có `confidence` thấp có thật sự sai nhiều hơn không, trước khi đặt ngưỡng nào.
