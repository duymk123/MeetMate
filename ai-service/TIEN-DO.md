# Tiến độ ai-service

| Mục | Nội dung |
|---|---|
| Người phụ trách | Nam |
| Nhánh | `dev/nam` |
| Tài liệu | [04-transcript.md](../docs/use-cases/04-transcript.md), [05-minutes.md](../docs/use-cases/05-minutes.md), [ai-service-openapi.yaml](../docs/api/ai-service-openapi.yaml), [06-task.md](../docs/use-cases/06-task.md), [docs/ai](../docs/ai), [docs/database/ai](../docs/database/ai), [docs/kafka/events.md](../docs/kafka/events.md) |

File này ghi phần code đã làm của service. Link PR, kết quả review và ngày merge vẫn ghi ở file chia việc trên Google Sheet. Cách cập nhật file này ở mục "Cập nhật file tiến độ" của [WORKFLOW.md](../WORKFLOW.md).

Trạng thái dùng chung: `Chưa bắt đầu`, `Đang làm`, `Cần sửa`, `Chờ review`, `Đã merge`, `Tạm hoãn`.

## Việc nền

Việc nền không có dòng riêng trên file chia việc. Người phụ trách theo dõi ở đây.

| Mã | Giai đoạn | Việc | Ưu tiên | Trạng thái |
|---|---|---|---|---|
| NEN-AI-01 | 1 | Thử STT trên GPU | M | Đang làm |
| NEN-AI-02 | 2 | Image ai-service chạy GPU | M | Đang làm |
| NEN-AI-03 | 3 | Nền LLM, prompt, lưu audio | M | Đang làm |

### NEN-AI-01 Thử STT trên GPU

Phiên âm trực tiếp là phần rủi ro lớn nhất của dự án. Nam đo trước khi viết ai-service thật, trên máy có RTX 3050 4 GB.

- [ ] Đã có [ba mẫu tổng hợp](../docs/ai/audio/vi/) và lời chuẩn. Còn bổ sung kịch bản nhóm tự thu theo C16
- [ ] Chạy faster-whisper bản `small` `int8` cùng pyannote trên GPU
- [x] Đo sơ bộ độ trễ mỗi đoạn, VRAM và WER tiếng Việt của Whisper trên mẫu tổng hợp
- [x] Ghi kết quả vào [docs/ai/evaluation.md](../docs/ai/evaluation.md)
- [x] Đề xuất nạp sẵn model, so sánh model trên giọng thật và phương án chuyển pyannote sang CPU nếu thiếu VRAM

Xong khi docs/ai/evaluation.md có số đo và nhóm chốt cách chạy STT.

### NEN-AI-02 Image ai-service chạy GPU

- [x] Đổi base image trong `Dockerfile` sang image có CUDA runtime và cuDNN
- [x] Thêm thư viện STT và pyannote vào `requirements.txt`
- [x] Chạy `docker compose -f docker-compose.yml -f docker-compose.gpu.yml up -d --build --no-deps ai-service` sau khi khởi động ai-db, Kafka và tạo topic. Kiểm GPU bằng `nvidia-smi` trong container
- [x] Ghi lệnh kiểm vào [docs/local-development.md](../docs/local-development.md)

Xong khi ai-service chạy trên GPU bằng docker-compose.gpu.yml.

### NEN-AI-03 Nền LLM, prompt, lưu audio

Làm trước UC-SUM-01 và UC-TASK-01.

- [x] UC-TEAM-07 cung cấp chế độ LLM qua `/api/v1/ai/llm-modes` cho SCR-07 và `/internal/llm-modes` cho team-service
- [x] Lớp `LlmProvider` cho hai chế độ `EXTERNAL_API` và `INTERNAL` (C04), có timeout, retry
- [x] Prompt có phiên bản, đọc từ bảng `prompt_templates` theo docs/database/ai và docs/ai/prompts
- [x] Lưu và đọc audio trên MinIO bucket `meetmate-audio`, URL ký tạm khi trả về
- [x] Test cho provider (giả lập API lỗi, hết thời gian), đọc prompt theo phiên bản
- [x] Không log nội dung phiên âm hay biên bản (P13)

Xong khi `pytest` trong ai-service qua.

## Use case

Mã việc lấy theo file chia việc. Cột "Cần nền" là việc nền phải xong trước khi ghép thật.

| Mã việc | Use case | Tên | Giai đoạn | Trạng thái | Cần nền |
|---|---|---|---|---|---|
| NAM-03 | UC-TRANS-01 | Phiên âm trực tiếp, hiển thị theo người nói | 2 | Đang làm | NEN-AI-01, NEN-AI-02; NEN-MEET-02 (meeting-service); NEN-DESK-04 (desktop-app) |
| NAM-04 | UC-TRANS-02 | Xem lại bản phiên âm, nghe lại đoạn audio | 2 | Đã merge | NEN-AI-03 (phần lưu audio); NEN-MEET-02 |
| NAM-07 | UC-TRANS-03 | Tìm kiếm trong bản phiên âm | 3 | Đã merge | NEN-MEET-02 (`/viewable`) |
| NAM-08 | UC-SUM-01, UC-SUM-02 | Tự động tạo tóm tắt và đọc tiến độ xử lý sau họp | 3 | Đã merge | NEN-AI-03, NEN-MEET-02 |
| NAM-09 | UC-TASK-01 | Tự động trích xuất công việc từ cuộc họp | 3 | Đã merge | NEN-AI-03, NEN-TASK-02 (trích xuất lại) |
| NAM-10 | UC-SUM-04 | Tạo lại tóm tắt | 3 | Đã merge | NEN-AI-03 |
| NAM-13 | UC-TRANS-04 | Sửa lỗi phiên âm, gán tên người nói | 5 | Đã merge | NEN-MEET-02 |
| NAM-14 | UC-MEET-10 | Nhập file ghi âm có sẵn để xử lý | 5 | Đã merge | NEN-AI-03 (phần lưu audio) |
| NAM-15 | UC-SUM-07 | Hỏi đáp về nội dung cuộc họp dựa trên phiên âm | 5 | Đã merge | NEN-AI-03, NEN-MEET-02 |
| NAM-16 | UC-ADM-02 | Cấu hình AI | 5 | Đã merge | NEN-AI-03 |
| NAM-17 | UC-ADM-04 | Cấu hình thời gian lưu dữ liệu | 5 | Đã merge | |
| NAM-18 | UC-ADM-05 | Xem thống kê sử dụng hệ thống | 5 | Đã merge | |

Chi tiết phần việc của từng dòng ở cột "Phần việc cần làm" của file chia việc.

## Nhật ký

Thêm dòng mới ở cuối bảng sau mỗi lần code.

| Ngày | Người | Mã | Đã làm |
|---|---|---|---|
| 2026-12-13 | Nam | | Tạo file tiến độ. Repo mới có khung FastAPI (health, outbox, token service), chưa có phần STT và LLM |
| 2026-12-14 | Nam | NAM-03 | Thêm WebSocket audio, kiểm JWT và quyền từ meeting, ACK sau khi lưu PCM, VAD, bản tạm, chốt đoạn theo người nói, xử lý tiếng lọt giữa mic, Kafka và API đọc bù SCR-11. Đã chạy `alembic upgrade head` và `python -m pytest -q` (17 test) với MySQL 8, MinIO, Kafka và WAV tiếng Việt tổng hợp. Smoke dùng faster-whisper small thực và meeting giả lập. Đã kiểm nhãn của hai người bằng dữ liệu giả lập. Máy kiểm chưa cấu hình HF_TOKEN để tải trọng số pyannote. |
| 2026-12-14 | Nam | NAM-03, NEN-AI-02 | Đã build image bằng `docker build -t meetmate/ai-service:nam03-local ai-service` và chạy container với `--gpus all`. Health trả 200. Trên RTX 4050 Laptop 6 GB, faster-whisper small INT8 xử lý mẫu tiếng Việt tổng hợp 6,137 giây trong 5,04 giây lần đầu và 0,28 giây khi model đã nạp. Đây là thời gian STT trên một mẫu. Còn đo độ trễ đến SCR-11 và WER trên bộ audio họp tiếng Việt tự dựng theo C16. |
| 2026-12-19 | Nam | NEN-AI-01 | Chạy `python -m scripts.benchmark_stt /samples` và `--partial` trong Docker GPU với 3 WAV tổng hợp, 5 lượt mỗi mẫu. RTX 4050 6 GB, small INT8, WER bản chốt 65,71%. Còn thiếu HF_TOKEN có quyền tải pyannote (HTTP 401), lượt đo trên RTX 3050 4 GB với giọng thật và quyết định của nhóm. |
| 2026-12-19 | Nam | NEN-AI-02 | Build và chạy riêng ai-service bằng Compose GPU vì Docker Hub từ chối tải `minio/minio` khi chạy toàn hệ thống. `nvidia-smi` nhận RTX 4050 Laptop 6 GB, PyTorch báo CUDA 12.4 và cuDNN 9.1. `pip check` đạt, health trả UP. `SpeechEngine.recognize` với faster-whisper small trên mẫu 1.wav trả 1 đoạn bằng CUDA `int8_float16`. Đã kiểm import pyannote, chưa chạy phân tách người nói do thiếu HF_TOKEN. |
| 2026-12-19 | Nam | NAM-03 | Đã kiểm JWT ký bằng khóa thử và MeetingClient với phản hồi HTTP giả lập, WebSocket, VAD, faster-whisper small trên WAV tiếng Việt, MySQL 8.4, Kafka, outbox, REST đọc bù và thu hồi quyền. Đã chạy `alembic upgrade head` và `python -m pytest -q` với DB và Kafka riêng, đủ 17 test qua. Dùng S3rver cục bộ thay MinIO. Chưa kiểm cả hệ thống với Keycloak, meeting-service, notification-service, MinIO và trọng số pyannote thật. |
| 2026-12-19 | Nam | NAM-04, NEN-AI-03 | Kiểm quyền meeting internal cho segments, speakers và audio. Cắt WAV đúng đoạn, ký URL tối đa 5 phút và dọn object tạm. Đã chạy `alembic upgrade head`, `python -m pytest -q` (22 test qua với MySQL, Kafka, Whisper, S3rver và HTTP meeting giả lập), kiểm thêm hai luồng nói cùng lúc bằng `pytest tests/test_playback.py` và cắt WAV nhập bằng FFmpeg trong Docker. Chưa thử với MinIO và meeting-service thật. Phần LLM và prompt của NEN-AI-03 chưa làm. |
| 2026-12-20 | Nam | NAM-07 | Tìm trong một cuộc họp và các cuộc họp được xem của nhóm qua `/internal/meetings/viewable`. Kiểm quyền, dấu tiếng Việt, ký tự tổ hợp, giới hạn 500 đoạn và phân trang theo cuộc họp. Chạy `alembic upgrade head` và `python -m pytest -q` với `NAM07_TEST_DB_URL` trỏ tới MySQL riêng. 24 test qua, gồm 4 test NAM-07. Bỏ qua 2 test audio cần Kafka và S3. Kiểm HTTP meeting-service bằng MockTransport. |
| 2026-12-20 | Nam | NAM-08, NEN-AI-03 | Tạo job từ meeting.ended, phiên âm bù, xử lý luồng trộn và file nhập, prompt v1, LLM theo chế độ đã chụp, chia phần, kiểm bằng chứng, outbox. Sau tóm tắt chuyển EXTRACTING chờ NAM-09. Chạy `alembic upgrade head` và `python -m pytest -q --ignore=tests/test_summary_kafka.py` trên MySQL riêng (35 qua, bỏ qua 2 test audio). `python -m pytest -q tests/test_summary_kafka.py` qua trên Kafka và MySQL riêng. HTTP LLM, STT và đọc audio trong test mới dùng giả lập. Chưa thử với meeting-service và notification-service thật. |
| 2026-12-22 | Nam | NEN-AI-03, NAM-08 | UC-TEAM-07 đọc chế độ LLM và kết quả thử gần nhất, chỉ SVC_TEAM gọi API nội bộ. UC-SUM-01/02 đọc `/api/v1/transcripts/{meetingId}/processing` sau khi kiểm quyền qua meeting-service. Kiểm bằng `alembic upgrade head` và `python -m pytest -q` với `AI_API_TEST_DB_URL` cùng bộ MySQL, Kafka, MinIO riêng. 47 test qua trên nhánh API, 70 test qua khi ghép thử code với NAM-09/10 của PR #43. Phản hồi kiểm quyền từ meeting-service được mô phỏng. NEN-AI-01 vẫn cần HF_TOKEN, mẫu giọng thật và RTX 3050 4 GB theo [kế hoạch đo](../docs/ai/evaluation.md). |
| 2026-12-20 | Nam | NAM-09 | Worker xử lý EXTRACTING, kiểm schema và lời gốc, gộp tối đa 30 gợi ý, lưu ai_results và outbox actionitems.extracted cùng trạng thái COMPLETED. Khi lỗi giữ biên bản và phát EXTRACTION_FAILED. `alembic upgrade head`, `python -m pytest -q --ignore=tests/test_summary_kafka.py -rs` qua 52 test, bỏ qua 2 test audio thiếu WAV và S3. `python -m pytest -q tests/test_summary_kafka.py` qua trên broker và MySQL riêng. |
| 2026-12-20 | Nam | NAM-09, NAM-10 (UC-SUM-04 A1) | Đã nối `POST /internal/meetings/{meetingId}/reprocess` với worker và `GET /internal/tasks` khi yêu cầu trích xuất lại. Thử với task-service Java, MySQL, Kafka thật và dữ liệu sprint-3. Lần đầu tạo 4 gợi ý, sau khi đặt 1 OPEN và 1 REJECTED, lần sau chỉ thay 2 SUGGESTED. Dùng JWT thử, giả lập Keycloak, team-service, LLM và bên gọi meeting-service. Chưa thử từ SCR-13 qua Gateway. |
| 2026-12-20 | Nam | NAM-10 | Hoàn thiện UC-SUM-04. Kiểm hạn theo giờ MySQL, ưu tiên người nói đã sửa riêng từng đoạn. Bổ sung 6 test về tên người nói, chạy đồng thời, hoàn tác, hết hạn, phiên âm đã sửa và giới hạn 5 lần. Chạy `alembic upgrade head`, `python -m pytest -q --ignore=tests/test_summary_kafka.py -rs` (58 qua, 2 test audio thiếu WAV và S3), `python -m pytest -q tests/test_summary_kafka.py` (1 qua), `.\mvnw.cmd -pl meeting-service verify` (254 qua). Thử HTTP với meeting-service Java, worker AI, MySQL và Kafka riêng. Phát hành bản 1 rồi tạo bản 2, bản 1 giữ nguyên. Đã kiểm 403, 409 và 503 không trừ lượt. Dùng dữ liệu sprint-3, giả lập Keycloak và LLM, chưa qua Gateway và SCR-13. |
| 2026-12-22 | Nam | NAM-09, NAM-10 | PR #43 đồng bộ main 08130b3. Giữ API tạo lại và bước trích xuất, tách chọn prompt để dùng được cấu hình khi ghép NAM-16. Kiểm tra bản ghép cục bộ các PR #42–#45 bằng `python -m pytest -q` qua 99 test với MySQL, Kafka và MinIO riêng. |
| 2026-12-22 | Nam | NAM-14 | UC-MEET-10 mở phiên, xem phần đã nhận, ghi đè từng phần 8 MiB, ghép và kiểm âm thanh V08, dọn phiên sau 24 giờ, tra cứu nội bộ cho meeting-service. Worker IMPORT đọc từng phút PCM, giữ chung nhãn giọng. `alembic upgrade head` và `python -m pytest -q` qua 47 test với MySQL, Kafka và MinIO riêng (bitnamilegacy/minio). Kiểm WAV, MP3, M4A, WebM, sự kiện meeting.ended và lưu đoạn IMPORT. Thử Whisper small int8 trên CPU với `docs/ai/audio/vi/1.wav` và hai lượt nói giả lập. Chưa có HF_TOKEN và model pyannote để kiểm tách giọng thật. Test dùng phản hồi team-service và sự kiện meeting-service giả. |
| 2026-12-22 | Nam | NAM-14 | PR #42 đồng bộ main 08130b3. Tách vị trí đăng ký API nhập ghi âm để giữ cả router tạo lại tóm tắt. Kiểm tra bản ghép cục bộ các PR #42–#45 bằng `python -m pytest -q` qua 99 test với MySQL, Kafka và MinIO riêng. |
| 2026-12-22 | Nam | NAM-13 | UC-TRANS-04. PATCH sửa nội dung hoặc người nói từng đoạn, lưu lịch sử. PUT gán người tham gia hoặc khách theo nhãn. Kiểm chủ trì, hạn lưu, version và tên khi tìm kiếm. Chạy `python -m alembic upgrade head`, `python -m pytest -q -rs` trên MySQL riêng với `NAM13_TEST_DB_URL` (47 qua, gồm 12 test NAM-13, bỏ qua 3 test cần WAV, S3 hoặc Kafka). Thử thêm FastAPI qua ASGI với meeting-service Java qua HTTP, MySQL 8.4 và Keycloak giả lập. Thành viên sửa bị 403, chủ trì gán tên và sửa được, thành viên đọc lại đúng. |
| 2026-12-22 | Nam | NAM-15 | UC-SUM-07 kiểm quyền và trạng thái ENDED, tìm đoạn FINAL bằng FULLTEXT ngram kèm ngữ cảnh (mặc định 12 đoạn), kiểm nguồn theo qa-v1. V15 chỉ lưu bộ đếm theo ngày của nhóm và hoàn lượt khi LLM_UNAVAILABLE. Kiểm `alembic upgrade head`, `alembic downgrade -1`, nâng lại, `docker compose config --quiet` và `python -m pytest -q` (44 test qua, có NAM15_TEST_DB_URL, MySQL, Kafka và MinIO riêng). Đã thử bộ sprint-3 và hai yêu cầu tranh lượt cuối. Mô phỏng phản hồi LLM và meeting-service, chưa chạy toàn luồng qua Gateway thật. |
| 2026-12-22 | Nam | NAM-15 | PR #44 đồng bộ main 08130b3. Giữ kiểm quyền xem và sửa của NAM-13, tách vị trí đăng ký API hỏi đáp khỏi tab AI. Kiểm tra bản ghép cục bộ các PR #42–#45 bằng `python -m pytest -q` qua 99 test với MySQL, Kafka và MinIO riêng. |
| 2026-12-22 | Nam | NAM-16 | Thêm API quản trị cấu hình và gọi thử LLM, kiểm ADMIN, model STT đã cài, loại prompt, version và xác nhận khi LLM lỗi. Ghi nhật ký thay đổi, giữ cấu hình cho job đã bắt đầu, cấp danh sách chế độ cho desktop và team-service. Chạy `alembic upgrade head` và `python -m pytest -q -x` qua 49 test với MySQL, MinIO, Kafka và Whisper small trên CPU. Hai test âm thanh từng lỗi khi chạy lại, đã qua ở lượt cuối. Kiểm tra LLM bằng HTTP cục bộ và giả lập, chưa thử nhà cung cấp thật hoặc qua Gateway thật. |
| 2026-12-22 | Nam | NAM-17 | UC-ADM-04 tính lại hạn khi đổi số ngày, chặn nghe lại khi hết hạn và dọn PCM, WAV tạm, file nhập USED trên MinIO. Mức 0 đợi job COMPLETED. Có thử lại và lifecycle dự phòng theo tag. Chạy `python -m alembic upgrade head`, `python -m pytest -q` qua 72 test trên nhánh riêng và 101 test khi ghép thử với NAM-09, 10, 15. Dùng MySQL, MinIO, Kafka riêng, mô phỏng lỗi xóa từng object. `npm --prefix desktop-app test -- admin-retention.test.tsx` qua 13 test với Gateway giả. Chưa chạy qua Gateway thật hoặc đợi MinIO tự quét lifecycle dài ngày. |
| 2026-12-22 | Nam | NAM-18 | Thêm GET /api/v1/admin/ai/stats cho ADMIN, kỳ 7/30/90 ngày. Gộp khoảng thời gian trùng nhau của các đoạn FINAL theo cuộc họp, đếm job theo thời điểm hoàn tất, chế độ LLM và lý do lỗi. Chạy `python -m alembic upgrade head` và `python -m pytest -q` qua 72 test với MySQL riêng (`NAM18_TEST_DB_URL`), MinIO, Kafka và Whisper small trên CPU. |
| 2026-12-22 | Nam | NAM-03 đến NAM-18 | Ghép 12 việc có nội dung trên `integration/nam-03-18` từ main `7a578cb`, gồm cả code của PR #43 và #44 đã đóng. Giữ cấu hình LLM của NAM-16 và bổ sung API tiến độ của NAM-08. Chạy `python -m alembic upgrade head`, `python -m pytest -q` qua 112 test với MySQL, MinIO, Kafka riêng và Whisper trên CPU. Chạy `.\mvnw.cmd -o -pl meeting-service,task-service,team-service verify` qua 390 test. Chưa kiểm thử pyannote trên GPU. |
| 2026-12-22 | Nam | NAM-08, NAM-09, NAM-10, NAM-15, NAM-17, NAM-18 | Thêm GET /internal/audio-retention chỉ cho SVC_MEETING, giữ hạn đã chốt trong meeting.ended và khi khởi động lại. Alembic 0005. Chạy `python -m alembic upgrade head`, `python -m pytest -q` qua 112 test trên MySQL, Kafka, MinIO riêng. Đối chiếu thêm sự kiện với EventDecoder Java. Chưa chạy pyannote GPU thật. |
| 2026-12-22 | Duy | NAM-08, NAM-09, NAM-10 | PR #48 đã merge vào `main`. Làm thay Nam, đã merge ở PR #50: model `gpt-oss` dùng hết token cho phần suy luận nên tóm tắt báo `LLM_UNAVAILABLE`, nay gửi `reasoning_effort: low`; lỗi 400 `json_validate_failed` thì hỏi lại một lần; 429 thì chờ theo `Retry-After` (tối đa 120 giây). Outbox không còn hai sự kiện trùng `created_at` trên Windows. Kiểm: `pytest` trên MySQL tạm 106 qua, 6 bỏ qua vì cần Kafka, MinIO, file WAV; chạy thật một cuộc họp hai người, có biên bản và 4 việc gợi ý |
| 2026-12-22 | Duy | NAM-03 | Làm thay Nam, đã merge ở PR #50: lọc câu Whisper bịa ở đoạn ồn (ví dụ "Hãy subscribe cho kênh…") trong `app/live/speech.py`, không ghi nội dung bị lọc ra log. Chạy `python -m pytest -q` trên MySQL tạm: 109 qua, 5 bỏ qua (cần Kafka, MinIO, file WAV) |
| 2026-12-22 | Duy | NAM-03, NAM-08 | Làm thay Nam, chưa merge. Sửa lỗi gặp khi họp thật ở `HOST_LOOPBACK`: câu ngắn không tách được người nói vẫn ra chữ, tạm gán cho người vừa nói (trước đây ném lỗi, chờ phiên âm bù); giọng nói dưới 1,5 giây không tự tạo người mới; phiên âm sau họp không chặn phiên âm trực tiếp của cuộc họp khác; luồng trộn ngắt đoạn theo từng câu thay vì gộp cả buổi thành một đoạn; "Phiên âm đang chậm" tự tắt khi đuổi kịp. Kiểm: `python -m pytest -q` trên MySQL tạm 114 qua, 5 bỏ qua (cần Kafka, MinIO, file WAV). Chạy model thật (small, `cuda`; pyannote CPU) với giọng mẫu: câu 0,5 đến 1 giây đều ra chữ; 52 giây audio sau họp ra 12 đoạn, dài nhất 5,4 giây; cuộc họp khác trong lúc đó chờ tối đa 2,4 giây. Còn tồn: ngưỡng ghép giọng 0,72 lúc họp gộp nhầm hai giọng mẫu (độ giống khác người 0,68 đến 0,91), tách cả buổi sau họp thì đúng; cần đo bằng giọng thật trước khi đổi ngưỡng |
