# Đánh giá chất lượng AI

Tài liệu này mô tả cách nhóm đo chất lượng tóm tắt, trích xuất việc và hỏi đáp, trước khi đổi phiên bản prompt hay đổi model. Chất lượng phiên âm (WER) đo riêng theo NFR-03.

Chưa có ngưỡng đạt nào được chốt. Nhóm chạy lần đo đầu trên bộ dữ liệu dưới, rồi ghi ngưỡng vào decision log, giống cách làm với các con số NFR.

## NEN-AI-01 · Đo thử STT ngày 19/12/2026

Máy đo dùng RTX 4050 Laptop 6 GB (6.141 MiB), driver 581.86, Docker GPU và faster-whisper 1.1.1, model `small` INT8. Máy mục tiêu C16 dùng RTX 3050 4 GB. Các số dưới đây chỉ áp dụng cho máy đo. Hugging Face trả HTTP 401 khi lấy cấu hình pyannote 3.1. Cả hai lượt đo chạy Whisper riêng.

Ba [câu tự soạn](audio/vi/reference.txt) gồm 42 từ tính theo khoảng trắng, đọc bằng eSpeak NG 1.51 (`-v vi -s 125 -a 75`), chuyển bằng SoX sang PCM mono 16 kHz 16 bit. Tổng thời lượng 15,249 giây. Mẫu dùng để kiểm tra lại pipeline. Cần thu kịch bản nhóm tự đóng vai để đánh giá NFR-03 trên giọng thật.

| Mẫu | Độ dài | Số từ | Bản chốt, 5 lần (ms) | Trung vị | Lỗi gộp | Bản tạm, trung vị |
|---|---:|---:|---|---:|---:|---:|
| [1](audio/vi/1.wav) | 6,137 s | 16 | 287, 282, 280, 279, 339 | 282 ms | 20/80 | 241 ms |
| [2](audio/vi/2.wav) | 4,990 s | 15 | 1684, 1863, 2563, 1482, 2380 | 1863 ms | 67/75 | 2797 ms |
| [3](audio/vi/3.wav) | 4,122 s | 11 | 1412, 2678, 2563, 1428, 2451 | 2451 ms | 51/55 | 1327 ms |

| Cấu hình | Lần đầu, gồm nạp model và xử lý mẫu 1 | VRAM nền → đỉnh toàn GPU | WER gộp 5 lượt |
|---|---:|---:|---:|
| Bản chốt, beam 3 | 5,576 s | 1381 → 2077 MiB (+696) | 138/210 = 65,71% |
| Bản tạm, beam 1 | 4,329 s | 1398 → 2219 MiB (+821) | 160/210 = 76,19% |

Đo thời gian gọi `SpeechEngine.recognize` trên toàn bộ mỗi WAV sau khi nạp model. Mỗi cấu hình chạy ở tiến trình riêng. WER là tổng số phép thay, xóa, thêm theo khoảng cách Levenshtein chia tổng số từ chuẩn qua 5 lượt, bỏ lần nạp đầu. Chuẩn hóa Unicode NFC, chữ thường, bỏ dấu câu và giữ dấu tiếng Việt. `nvidia-smi` lấy mẫu mỗi 50 ms, gồm cả ứng dụng khác trên GPU. Đỉnh thực giữa hai lần lấy mẫu có thể cao hơn.

**Đề xuất cho nhóm.** Giữ beam 3 cho bản chốt khi thử tiếp. Nạp sẵn model trước khi nhận tiếng vì lần đầu đã vượt 3 giây. Mẫu 3 có lần mất 2,678 giây chỉ riêng STT, còn 322 ms cho VAD, hàng đợi, Kafka và giao diện. Cần đo từ lúc ngừng câu tới khi SCR-11 hiển thị để kết luận NFR-01. Chạy lại trên RTX 3050 với pyannote cùng GPU, thử `DIARIZATION_DEVICE=cpu` nếu thiếu VRAM. So sánh WER với Whisper medium và PhoWhisper-medium trên cùng bản thu tự dựng trước khi nhóm chốt model theo C16.

### Chạy lại từ gốc repo bằng PowerShell

Script dùng [mã xử lý của ai-service](../../ai-service/scripts/benchmark_stt.py). Lần đầu cần mạng để tải model. Để chạy chế độ trộn, tài khoản cần quyền đọc cả [speaker-diarization-3.1](https://huggingface.co/pyannote/speaker-diarization-3.1) và [segmentation-3.0](https://huggingface.co/pyannote/segmentation-3.0). Đặt `HF_TOKEN` trong `.env` cục bộ. Với Compose GPU, chạy các lệnh sau sau khi chuẩn bị môi trường theo [hướng dẫn local](../local-development.md).

```powershell
docker compose -f docker-compose.yml -f docker-compose.gpu.yml build ai-service
$benchArgs = @('compose','-f','docker-compose.yml','-f','docker-compose.gpu.yml','run','--rm','--no-deps',
  '-v',"${PWD}/ai-service/scripts:/app/scripts:ro",'-v',"${PWD}/docs/ai/audio/vi:/samples:ro",
  '-e','STT_MODEL=small','ai-service','python','-m','scripts.benchmark_stt','/samples')
docker @benchArgs
docker @benchArgs --partial
docker @benchArgs --mixed
```

### NEN-AI-01 · Còn phải kiểm thử trên RTX 3050 4 GB

Ngày 22/12/2026 chưa có `HF_TOKEN` và chưa có model pyannote trong bộ nhớ đệm. Máy kiểm tra dùng RTX 4050 Laptop 6 GB. Chưa có số liệu tách giọng thật trên máy mục tiêu C16.

- [ ] Dùng tài khoản đã được cấp quyền hai model ở trên. Đặt `HF_TOKEN` trong `.env` cục bộ, không đưa token vào lệnh, ảnh chụp hoặc Git.
- [ ] Chuẩn bị kịch bản tiếng Việt tự đọc với ít nhất hai người đồng ý tham gia, có đổi lượt và ngắt lời. Không dùng nội dung họp thật. Lưu ngoài repo các file `1.wav`, `2.wav`… (PCM mono 16 kHz, 16 bit), mỗi file tương ứng một dòng trong `reference.txt`. Ghi riêng mốc đổi người để đối chiếu.
- [ ] Trên RTX 3050 4 GB, thay đường dẫn `docs/ai/audio/vi` trong lệnh trên bằng thư mục mẫu vừa thu. Chạy `docker @benchArgs --mixed` với `DIARIZATION_DEVICE=cuda`. Ghi thời gian nạp, độ trễ từng đoạn qua 5 lượt, VRAM nền và đỉnh, WER và lỗi thiếu bộ nhớ nếu có. Nếu phải chuyển pyannote sang CPU thì ghi riêng kết quả.
- [ ] WER chỉ đo lỗi từ. Đưa cùng bản thu qua luồng nhập file, đối chiếu nhãn trong SCR-12 với mốc đổi người, kể cả hai bên mốc 60 giây. Đo riêng độ trễ từ lúc ngừng nói tới khi SCR-11 hiển thị trên luồng trực tiếp. Ghi kết quả tổng hợp, không chép nội dung bản thu vào báo cáo.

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
