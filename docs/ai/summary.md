# Tóm tắt biên bản (summary-v1)

Use case: UC-SUM-01, UC-SUM-04. Đầu ra đi vào `summary.generated` và thành `MinutesContent` của meeting-service.

| Mục | File |
|---|---|
| Prompt system | [prompts/summary-v1.system.txt](prompts/summary-v1.system.txt) |
| Prompt user, một lần gọi | [prompts/summary-v1.user.txt](prompts/summary-v1.user.txt) |
| Prompt user, từng phần | [prompts/summary-v1.partial.user.txt](prompts/summary-v1.partial.user.txt) |
| Prompt user, gộp | [prompts/summary-v1.merge.user.txt](prompts/summary-v1.merge.user.txt) |
| Schema đầu ra | [schemas/summary-output.schema.json](schemas/summary-output.schema.json), [schemas/summary-partial.schema.json](schemas/summary-partial.schema.json) |
| Ví dụ | [examples/sprint-3/](examples/sprint-3/) |

## Luồng xử lý

```mermaid
flowchart TD
    A[Job sang SUMMARIZING] --> B[Lấy đoạn FINAL theo start_ms, bỏ từ đệm]
    B --> C{Phiên âm từ 50 từ trở lên? V12}
    C -- Không --> X[processing.failed INSUFFICIENT_CONTENT]
    C -- Có --> D[Gán mã S001.., P1..; dựng biến prompt]
    D --> E{Vừa giới hạn ngữ cảnh?}
    E -- Có --> F[Gọi prompt tóm tắt]
    E -- Không --> G[Chia phần, gọi prompt từng phần]
    G --> H[Gọi prompt gộp]
    F --> I[Kiểm schema; sai thì gọi lại một lần]
    H --> I
    I --> J[Kiểm bằng chứng, đổi mã sang UUID]
    J --> K[Lưu ai_results, ghi outbox summary.generated]
```

## Chuẩn bị đầu vào

| Bước | Quy tắc |
|---|---|
| Chọn đoạn | `transcript_segments` của cuộc họp, `status = 'FINAL'`, theo `start_ms`. Tạo lại (UC-SUM-04) dùng văn bản đã sửa và nhãn người nói đã gán |
| Bỏ từ đệm | Bỏ các từ đứng riêng như "ờ", "à", "ừm", "ơ" khi chúng là cả một cụm giữa hai dấu câu hoặc ở đầu câu. Không sửa từ khác. Đoạn rỗng sau khi bỏ thì bỏ khỏi prompt |
| Đếm từ (V12) | Đếm từ trên văn bản sau khi bỏ từ đệm, tách theo khoảng trắng. Dưới 50 từ thì không gọi LLM |
| Mã đoạn | `S001`, `S002`... theo thứ tự đoạn đưa vào prompt. Cuộc họp chia phần vẫn đánh mã liên tục trên toàn cuộc họp, để mã ở các phần không trùng nhau |
| Mã người | `P1`, `P2`... theo thứ tự trong `participants` của `meeting.ended`, chủ trì là `P1`. Khách và nhãn chưa gán không có mã người |
| Ngày họp | `started_at` quy về múi giờ nhóm, có thứ trong tuần |
| Chương trình họp | `agenda` của `meeting.ended` |
| Đánh dấu | `bookmarks` của `meeting.ended`, đổi `offsetMs` sang `[mm:ss]` |

Ví dụ biến `{{participants}}`:

```text
P1: Lan (chủ trì)
P2: Minh
P3: Hà
```

## Cuộc họp dài (UC-SUM-01 A1)

| Mục | Quy tắc |
|---|---|
| Khi nào chia | Số token của prompt đầy đủ cộng chỗ cho đầu ra vượt giới hạn ngữ cảnh của model đang dùng |
| Cắt ở đâu | Chỉ cắt giữa hai đoạn. Ưu tiên chỗ ngắt dài nhất giữa hai đoạn liền kề trong vùng gần giới hạn |
| Chồng lấn | Phần sau lặp lại vài đoạn cuối của phần trước, số đoạn lặp lấy từ cấu hình `SUMMARY_CHUNK_OVERLAP_SEGMENTS`, để chủ đề không bị cắt mất ngữ cảnh |
| Gọi từng phần | Gọi tuần tự hoặc song song tùy nhà cung cấp; mỗi phần kiểm theo `summary-partial.schema.json` |
| Gộp | Đưa JSON các phần (bỏ `partSummary` nếu quá dài) vào `{{partSummaries}}`. Prompt gộp không có phiên âm, nên chỉ dùng được mã đoạn đã có trong các phần |
| Gộp vẫn quá dài | Gộp theo cây: gộp từng nhóm phần liền kề trước, rồi gộp các kết quả |

Bước kiểm bằng chứng chạy trên kết quả gộp cuối, với bảng mã của toàn cuộc họp.

## Kiểm tra đầu ra

Chạy theo thứ tự, trên bản đã qua kiểm schema:

| Bước | Quy tắc | Ghi nhận |
|---|---|---|
| 1 | Bỏ mã đoạn không có trong bảng mã của job | Đếm `invalidEvidenceCount` để đánh giá prompt |
| 2 | Ý trong `points`, `decisions` còn `evidence` rỗng thì bỏ (BR-SUM-01) | Cộng vào `droppedItemCount` của `summary.generated` |
| 3 | Chủ đề không còn ý nào thì bỏ | Cộng vào `droppedItemCount` |
| 4 | `topics[].evidence` là hợp của `evidence` của chủ đề và của các ý trong chủ đề, bỏ trùng, xếp theo thời gian | |
| 5 | Bỏ mã người không có trong bảng mã người; đổi mã còn lại sang `userId` (`mentionedUserIds`) | |
| 6 | Đổi mã đoạn sang `segmentId` | |
| 7 | Không còn chủ đề và quyết định nào thì vẫn phát `summary.generated` với `overview` của LLM; chủ trì tự bổ sung ở UC-SUM-03 | |

`openIssues` không bắt buộc có bằng chứng, vì `MinutesContent` không có trường `evidence` cho vấn đề còn mở.

Đầu ra sau bước 6 lưu vào `ai_results.output` (kind `SUMMARY`) và đi vào trường `content` của `summary.generated`.

## Ví dụ

Đầu vào và đầu ra mong đợi cho cuộc họp mẫu ở [examples/sprint-3/](examples/sprint-3/):

| File | Nội dung |
|---|---|
| `transcript.txt` | Biến `{{transcript}}` đã dựng |
| `context.json` | Các biến còn lại và bảng mã sang UUID |
| `expected-summary.json` | Một đầu ra LLM hợp lệ, dùng làm mẫu chấm tay và test bước kiểm tra |

## Điểm cần đo khi có dữ liệu thật

| Câu hỏi | Cách đo |
|---|---|
| LLM có hay gắn sai mã đoạn không | Tỉ lệ `invalidEvidenceCount` trên số mã, theo [evaluation.md](evaluation.md) |
| Bỏ ý thiếu bằng chứng có làm mất ý đúng không | So `droppedItemCount` với ý đúng trong bộ chấm tay |
| Model nội bộ có theo được prompt tiếng Việt không | Chạy cùng bộ đánh giá cho `EXTERNAL_API` và `INTERNAL`, so điểm |
