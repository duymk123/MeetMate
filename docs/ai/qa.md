# Hỏi đáp về cuộc họp (qa-v1)

Use case: UC-SUM-07. API: `POST /api/v1/transcripts/{meetingId}/questions` trong [ai-service-openapi.yaml](../api/ai-service-openapi.yaml), trả `Answer`.

| Mục | File |
|---|---|
| Prompt system | [prompts/qa-v1.system.txt](prompts/qa-v1.system.txt) |
| Prompt user | [prompts/qa-v1.user.txt](prompts/qa-v1.user.txt) |
| Schema đầu ra | [schemas/qa-output.schema.json](schemas/qa-output.schema.json) |
| Câu hỏi mẫu | [examples/sprint-3/qa-cases.json](examples/sprint-3/qa-cases.json) |

## Luồng xử lý

| Bước | Quy tắc |
|---|---|
| 1. Kiểm điều kiện | Quyền xem phiên âm (BR-TRANS-03), phiên âm chưa bị xóa, câu hỏi 5 đến 500 ký tự, chưa vượt V15 |
| 2. Tìm đoạn | FULLTEXT `ngram` trên `transcript_segments.text` của cuộc họp, `status = 'FINAL'`, chế độ `NATURAL LANGUAGE MODE`. Lấy các đoạn điểm cao nhất, thêm một đoạn ngay trước và một đoạn ngay sau mỗi đoạn để có ngữ cảnh, giữ tối đa số đoạn theo cấu hình `QA_MAX_EXCERPTS` (mặc định 12) |
| 3. Không có đoạn | Trả `found = false`, `answer` là "Không tìm thấy nội dung này trong cuộc họp", không gọi LLM |
| 4. Gọi LLM | Theo chế độ đã chụp vào cuộc họp (BR-SUM-06). Mã đoạn `S001`... đánh theo thứ tự thời gian trong lần gọi |
| 5. Kiểm đầu ra | Kiểm schema. Bỏ mã trong `sources` không có trong các đoạn đã đưa. `found = true` mà không còn nguồn nào thì coi như không tìm thấy |
| 6. Trả kết quả | Đổi mã sang `segmentId`, kèm `startMs`, `speakerName`. `aiGenerated = true`. `remainingToday` theo V15 |

Câu hỏi tiếng Việt có nhiều từ chức năng ("đã", "là", "nào", "của"). Bước 2 bỏ các từ này khỏi chuỗi tìm kiếm theo một danh sách từ dừng trong code của ai-service, để điểm FULLTEXT dồn vào từ có nghĩa.

## Hạn mức và lưu trữ (V15)

| Mục | Quy tắc |
|---|---|
| Hạn mức | 20 câu mỗi người mỗi cuộc họp mỗi ngày, ngày tính theo múi giờ nhóm |
| Câu nào bị tính | Mọi câu qua được bước 1, kể cả câu trả về không tìm thấy. Câu lỗi do LLM (`LLM_UNAVAILABLE`) không bị tính |
| Lưu gì | Chỉ lưu số câu đã hỏi trong bảng `qa_usage` (`meeting_id`, `user_id`, `usage_date`, `question_count`). Không lưu câu hỏi, câu trả lời, đoạn tìm được |
| Log | Chỉ ghi `meetingId`, số đoạn tìm được, `found`, số token, độ trễ |

## Ví dụ

Với câu "Nhóm đã chốt demo với thầy vào ngày nào?" trên cuộc họp mẫu, bước 2 cần đưa được S010 vào `{{excerpts}}`. Một đầu ra LLM hợp lệ:

```json
{ "found": true, "answer": "Nhóm chốt demo với thầy vào thứ Sáu ngày 18/12, theo lời Lan.", "sources": ["S010"] }
```

Câu "Độ trễ phiên âm trên máy GPU là bao nhiêu?" phải trả `found = false`: phiên âm chỉ có số đo trên CPU. Đây là kiểu câu dễ làm LLM trả lời nhầm bằng số gần đúng nhất.
