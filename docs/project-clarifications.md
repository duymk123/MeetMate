# Decision log MeetMate

Mỗi quyết định có một mã `Cxx`. Code và tài liệu trỏ về mã này khi làm theo nó (`// C08: refresh token desktop ...`). Thứ tự ưu tiên khi các nguồn mâu thuẫn theo mục 1 [COMMON-ARCHITECTURE.md](../COMMON-ARCHITECTURE.md): xác nhận mới nhất của chủ dự án ghi ở đây đứng đầu.

Muốn đổi một quyết định đã chốt thì thêm mục mới, ghi rõ mục đó thay mục nào. Không sửa nội dung mục cũ.

| Mã | Chủ đề | Chốt | Ngày |
|---|---|---|---|
| [C01](#c01-meetmate-chạy-cạnh-ứng-dụng-họp-có-sẵn) | Mô hình tham gia họp | Đã được thay bởi C18 | 2026-12-13 |
| [C02](#c02-nguồn-audio-chủ-trì-chọn-chế-độ) | Nguồn audio | Cả hai cách, chủ trì chọn | 2026-12-13 |
| [C03](#c03-tự-host-stt) | Nơi chạy STT | Tự host faster-whisper | 2026-12-13 |
| [C04](#c04-llm-cấu-hình-theo-nhóm) | LLM và dữ liệu gửi ra ngoài | Cấu hình theo nhóm | 2026-12-13 |
| [C05](#c05-tín-hiệu-giám-sát-mặc-định) | Tín hiệu giám sát mặc định | S1, S4 mặc định; camera tùy chọn | 2026-12-13 |
| [C06](#c06-chủ-trì-thấy-số-người-trong-lúc-họp-chi-tiết-sau-họp) | Phạm vi chủ trì thấy | Số người realtime, chi tiết sau họp | 2026-12-13 |
| [C07](#c07-thời-gian-lưu-dữ-liệu) | Thời gian lưu dữ liệu | Audio ngắn nhất, phiên âm theo nhóm, giám sát xóa sau hạn giải trình | 2026-12-13 |
| [C08](#c08-refresh-token-desktop-lưu-bằng-safestorage) | Phiên đăng nhập desktop | Refresh token trong body, safeStorage | 2026-12-13 |
| [C09](#c09-windows-trước) | Hệ điều hành | Windows trước | 2026-12-13 |
| [C10](#c10-renderer-dùng-vite--react-router) | Framework renderer | Vite + React Router | 2026-12-13 |
| [C11](#c11-mọi-thành-viên-tạo-được-cuộc-họp) | Ai tạo cuộc họp | Mọi thành viên nhóm | 2026-12-13 |
| [C12](#c12-không-đồng-bộ-lịch-ngoài-ở-giai-đoạn-đầu) | Đồng bộ lịch ngoài | Không ở giai đoạn đầu | 2026-12-13 |
| [C13](#c13-số-ngày-lưu-cụ-thể) | Số ngày lưu cụ thể | Audio 7 ngày, giải trình 7 + 7 ngày, phiên âm 90 ngày, biên bản không tự xóa | 2026-12-13 |
| [C14](#c14-máy-chạy-stt) | Máy chạy STT | Đã được thay bởi C16 | 2026-12-13 |
| [C15](#c15-giá-trị-v01-đến-v16-trong-đặc-tả-use-case) | Giá trị trong đặc tả use case | V01 đến V16 theo đề xuất | 2026-12-13 |
| [C16](#c16-stt-chạy-trên-laptop-rtx-3050-của-nhóm) | Máy chạy STT | Dev và demo trên laptop RTX 3050 4 GB của nhóm, model chốt sau khi đo. Thay C14 | 2026-12-13 |
| [C17](#c17-bốn-vai-trò-trong-nhóm) | Vai trò trong nhóm | Trưởng nhóm, phó nhóm, thư ký, thành viên; chỉ trưởng nhóm gán | 2026-12-23 |
| [C18](#c18-gọi-video-ngay-trong-meetmate) | Mô hình tham gia họp | Gọi video trong MeetMate qua LiveKit Cloud, hoặc link họp ngoài như trước. Thay C01 | 2026-12-23 |

---

## C01. MeetMate chạy cạnh ứng dụng họp có sẵn

- Câu hỏi: MeetMate tự làm cuộc gọi video hay chạy cạnh ứng dụng họp có sẵn?
- Phương án: (a) chạy cạnh Meet, Zoom, Teams hoặc họp trực tiếp; (b) tự làm cuộc gọi bằng WebRTC.
- Chốt: (a), ngày 2026-12-13, chủ dự án xác nhận.
- Ảnh hưởng: không có thành phần WebRTC, không có server media. MeetMate không gọi API của Zoom, Meet, Teams. Âm thanh vào hệ thống qua các chế độ ở C02.

## C02. Nguồn audio: chủ trì chọn chế độ

- Câu hỏi: Lấy audio thế nào và xử lý tiếng lọt giữa các mic?
- Phương án: (a) mỗi máy gửi mic riêng; (b) một máy thu âm hệ thống; (c) cả hai, chủ trì chọn.
- Chốt: (c), ngày 2026-12-13, chủ dự án xác nhận.
- Ảnh hưởng:
  - `meetings.capture_mode` có các giá trị `PER_DEVICE`, `HOST_LOOPBACK`, `ROOM`, `IMPORT`. Mặc định `PER_DEVICE`.
  - `HOST_LOOPBACK`: máy chủ trì gửi mic của mình cộng âm thanh hệ thống (loopback). Dùng khi có người không cài MeetMate. Người nói được tách bằng pyannote, chủ trì gán tên.
  - Ở `PER_DEVICE`, ai-service bỏ đoạn có nội dung trùng trong cùng khoảng thời gian (tiếng loa lọt sang mic người khác). Ngưỡng trùng ghi ở đặc tả ai-service.
  - Thu loopback dùng `desktopCapturer` của Electron, khớp với C09 (Windows trước).

## C03. Tự host STT

- Câu hỏi: STT chạy ở đâu?
- Phương án: (a) tự host faster-whisper trên máy chủ có GPU; (b) dịch vụ STT đám mây.
- Chốt: (a), ngày 2026-12-13, chủ dự án xác nhận.
- Ảnh hưởng:
  - ai-service chạy faster-whisper. Model chọn giữa PhoWhisper và Whisper large-v3 theo kết quả đo WER (NFR-03).
  - Container ai-service cần GPU NVIDIA (NVIDIA Container Toolkit). Không có GPU thì chạy CPU với model nhỏ hơn, độ trễ NFR-01 không đảm bảo.
  - Audio không gửi tới bên thứ ba để phiên âm.
  - Máy chạy STT khi dev và khi demo: xem C14.

## C04. LLM cấu hình theo nhóm

- Câu hỏi: Dùng LLM nào, dữ liệu họp có được gửi ra ngoài không?
- Phương án: (a) API bên ngoài; (b) model chạy nội bộ; (c) cấu hình theo nhóm.
- Chốt: (c), ngày 2026-12-13, chủ dự án xác nhận.
- Ảnh hưởng:
  - ai-service có lớp `LlmProvider` với hai bản cài: `EXTERNAL_API` và `INTERNAL`.
  - Admin cấu hình nhà cung cấp, model, key cho từng bản cài (UC-ADM-02). Trưởng nhóm chọn chế độ của nhóm trong `team_settings`.
  - meeting-service chụp chế độ LLM của nhóm vào cuộc họp lúc tạo và gửi trong payload `meeting.ended`. Đổi cài đặt nhóm sau đó không đổi cuộc họp đã tạo.
  - Nhóm dùng `EXTERNAL_API` thì điều khoản đồng ý (UC-MEET-04) ghi rõ nội dung phiên âm được gửi tới nhà cung cấp LLM.
  - Chế độ mặc định của nhóm mới: `EXTERNAL_API`, theo đề xuất trong SYSTEM-OVERVIEW cho bản demo. Chủ dự án xác nhận lại nếu muốn khác.

## C05. Tín hiệu giám sát mặc định

- Câu hỏi: Tín hiệu giám sát nào bật mặc định, camera có bắt buộc không?
- Phương án: chọn trong S1 đến S5 (mục 5.3 SYSTEM-OVERVIEW).
- Chốt: S1 (dùng ứng dụng ngoài cuộc họp) và S4 (không tương tác) bật mặc định. Camera (S2, S3) tùy chọn theo từng cuộc họp. Ngày 2026-12-13, chủ dự án xác nhận.
- Ảnh hưởng:
  - Chính sách giám sát có cờ `cameraEnabled`, mặc định `false`. Chủ trì bật khi lên lịch hoặc sửa cuộc họp.
  - Cuộc họp tắt camera thì desktop không mở camera và không nạp MediaPipe.
  - Điều khoản đồng ý ghi rõ cuộc họp có dùng camera hay không.
  - S5 (dùng điện thoại) để giai đoạn sau.

## C06. Chủ trì thấy số người trong lúc họp, chi tiết sau họp

- Câu hỏi: Chủ trì thấy cảnh báo của từng người trong lúc họp, hay chỉ thấy tổng hợp sau họp?
- Phương án: (a) từng người realtime; (b) số người mất tập trung realtime, chi tiết sau họp; (c) chỉ sau họp.
- Chốt: (b), ngày 2026-12-13, chủ dự án xác nhận.
- Ảnh hưởng:
  - Trong lúc họp, `/topic/meetings/{id}/focus` chỉ mang số người đang có cảnh báo mở và tổng số người đang giám sát. Không có tên hay `userId`.
  - focus-service phát `focus.live-status` thay cho `focus.warning-raised`. Client gửi cảnh báo khi bắt đầu vượt ngưỡng và cập nhật khi tín hiệu kết thúc.
  - Chi tiết theo từng người chỉ có trong báo cáo sau họp (UC-FOCUS-05).
  - Người bị cảnh báo vẫn được nhắc riêng trên máy như trước.
  - Bổ sung ngày 2026-12-23, chủ dự án xác nhận: người trong phòng thấy mic và camera của MeetMate trên máy từng người đang bật hay tắt (UC-MEET-05 A6). Không ai thấy hình của người khác, và không thấy ai đang mất tập trung. Điều khoản đồng ý ghi rõ khi cuộc họp dùng camera. Cuộc họp gọi video trong MeetMate thì theo C18.

## C07. Thời gian lưu dữ liệu

- Câu hỏi: Giữ audio, phiên âm, dữ liệu giám sát bao lâu?
- Phương án: số ngày cho từng loại.
- Chốt: audio giữ ngắn nhất; phiên âm và biên bản giữ theo cài đặt của nhóm; dữ liệu giám sát xóa sau khi hết hạn giải trình. Ngày 2026-12-13, chủ dự án xác nhận.
- Ảnh hưởng:
  - MinIO có lifecycle rule xóa audio theo hạn admin cấu hình (UC-ADM-04).
  - `team_settings` có thời gian lưu phiên âm và biên bản. Scheduler của ai-service và meeting-service xóa theo hạn đó.
  - focus-service có hạn giải trình; scheduler xóa cảnh báo, giải trình và báo cáo chi tiết khi hết hạn.
  - Số ngày cụ thể: xem C13.

## C08. Refresh token desktop lưu bằng safeStorage

- Câu hỏi: Desktop giữ phiên đăng nhập thế nào?
- Phương án: (a) refresh token trong body, mã hóa bằng safeStorage; (b) Authorization Code + PKCE qua trình duyệt hệ thống.
- Chốt: (a), ngày 2026-12-13, chủ dự án xác nhận.
- Ảnh hưởng:
  - Khác mục 12.2 COMMON-ARCHITECTURE: không dùng cookie refresh.
  - auth-service có nhóm endpoint cho desktop (đăng nhập, refresh, đăng xuất) trả và nhận refresh token trong body. Tên endpoint chốt ở OpenAPI auth-service.
  - Main process mã hóa refresh token bằng `safeStorage` (DPAPI trên Windows), tự làm mới token. Renderer chỉ nhận access token trong bộ nhớ qua IPC.
  - Không log refresh token ở client lẫn server.

## C09. Windows trước

- Câu hỏi: Hỗ trợ hệ điều hành nào?
- Phương án: Windows; Windows và macOS.
- Chốt: Windows trước. macOS làm sau vì cần quyền ghi màn hình và trợ năng riêng. Ngày 2026-12-13, chủ dự án xác nhận.
- Ảnh hưởng:
  - electron-builder đóng gói bộ cài Windows. Kiểm thử trên Windows.
  - Code đọc cửa sổ foreground, thu loopback, lưu token để trong module riêng theo hệ điều hành, để thêm macOS không sửa phần còn lại.

## C10. Renderer dùng Vite + React Router

- Câu hỏi: Renderer dùng Next.js như COMMON-ARCHITECTURE hay Vite + React?
- Phương án: (a) Next.js export tĩnh; (b) Vite + React Router.
- Chốt: (b), ngày 2026-12-13, chủ dự án xác nhận.
- Ảnh hưởng: khác mục 17.1 COMMON-ARCHITECTURE ở phần route (React Router thay App Router). Các quy ước còn lại của mục 17 giữ nguyên: một api client duy nhất, endpoints, adapters, hooks TanStack Query, bảng lỗi theo `code`, quy tắc UI ở 17.5.

## C11. Mọi thành viên tạo được cuộc họp

- Câu hỏi: Ai được tạo cuộc họp?
- Phương án: (a) chỉ trưởng nhóm; (b) mọi thành viên.
- Chốt: (b), người tạo là chủ trì. Ngày 2026-12-13, chủ dự án xác nhận.
- Ảnh hưởng: meeting-service kiểm người tạo là thành viên nhóm qua team-service, gán `host_id` bằng `userId` từ JWT. Trưởng nhóm không tự động là chủ trì các cuộc họp người khác tạo.

## C12. Không đồng bộ lịch ngoài ở giai đoạn đầu

- Câu hỏi: Có đồng bộ Google Calendar hoặc Outlook không?
- Phương án: có; không.
- Chốt: không ở giai đoạn đầu. Ngày 2026-12-13, chủ dự án xác nhận.
- Ảnh hưởng: không có use case và service tích hợp lịch. Lịch họp chỉ nằm trong MeetMate, nhắc họp qua thông báo và email.

---

## C13. Số ngày lưu cụ thể

- Câu hỏi: C07 chốt nguyên tắc, chưa có số. Cần chốt: audio giữ bao nhiêu ngày, hạn giải trình cảnh báo bao nhiêu ngày, mặc định giữ phiên âm và biên bản của nhóm mới bao lâu, nhóm được chọn trong khoảng nào.
- Phương án:

  | Dữ liệu | (a) Ngắn | (b) Vừa | (c) Dài |
  |---|---|---|---|
  | Audio | Xóa ngay khi job AI `COMPLETED` | 7 ngày sau khi cuộc họp kết thúc | 30 ngày |
  | Hạn giải trình | 3 ngày từ khi báo cáo sẵn sàng | 7 ngày | 14 ngày |
  | Phiên âm (mặc định nhóm mới) | 30 ngày | 90 ngày | 365 ngày |
  | Biên bản đã phát hành (mặc định nhóm mới) | 180 ngày | 365 ngày | Không tự xóa |

- Đề xuất:
  - Audio: (b) 7 ngày. Đủ để chủ trì nghe lại đoạn nghi phiên âm sai và chạy lại STT nếu cần. Admin chỉnh trong khoảng 0 đến 30 ngày; chủ trì xóa sớm được. Hết hạn thì UC-TRANS-02 chỉ còn văn bản, không nghe lại được.
  - Hạn giải trình: (b) 7 ngày từ `focus.report-ready`. Chủ trì có thêm 7 ngày để xử lý giải trình. focus-service xóa cảnh báo, giải trình và báo cáo theo từng người khi cả hai hạn đã qua, tức chậm nhất 14 ngày sau họp. Chỉ giữ lại số liệu không tên của cuộc họp (số người được giám sát, số cảnh báo).
  - Phiên âm: mặc định (b) 90 ngày, nhóm chọn 30, 90, 180 hoặc 365 ngày. `task_sources` lưu sẵn trích đoạn (`quote`), nên xóa phiên âm không làm công việc mất bằng chứng.
  - Biên bản: mặc định (c) không tự xóa, nhóm chọn 180 ngày, 365 ngày hoặc không tự xóa. Biên bản ngắn và chứa quyết định của nhóm.
- Chốt: theo đề xuất, ngày 2026-12-13, chủ dự án xác nhận.
- Ảnh hưởng:
  - Cấu hình hệ thống: `audio.retention-days` mặc định 7, admin chỉnh trong khoảng 0 đến 30 (UC-ADM-04). MinIO lifecycle rule đọc giá trị này.
  - focus-service: `dispute-window-days` 7 và `dispute-review-days` 7. Scheduler xóa dữ liệu theo từng người khi hết cả hai hạn, giữ bảng số liệu không tên.
  - `team_settings`: `transcript_retention_days` mặc định 90, chỉ nhận 30, 90, 180, 365; `minutes_retention_days` mặc định `NULL` (không tự xóa), chỉ nhận 180, 365 hoặc `NULL`.
  - Đổi thời gian lưu của nhóm chỉ áp dụng cho cuộc họp tạo sau thời điểm đổi, giống cách chụp chính sách ở C04 và C05.
  - Giao diện báo trước khi audio hoặc phiên âm sắp bị xóa, ở màn hình xem lại cuộc họp.

## C14. Máy chạy STT

- Trạng thái: đã được thay bởi [C16](#c16-stt-chạy-trên-laptop-rtx-3050-của-nhóm) ngày 2026-12-13. Nội dung dưới giữ để tra cứu.
- Câu hỏi: C03 chọn tự host. Nhóm chạy STT trên máy nào khi dev và khi demo, máy đó có GPU gì?
- Phương án:

  | Phương án | Được | Mất |
  |---|---|---|
  | (a) Máy cá nhân của một thành viên có GPU NVIDIA | Không tốn tiền, có ngay | Phụ thuộc một người; máy phải bật khi cả nhóm test; cần mở mạng cho máy khác gọi tới |
  | (b) Máy chủ của trường hoặc phòng lab | Chạy ổn định, không dùng máy cá nhân | Phải xin phép; có thể bị hạn chế cài Docker, mở cổng |
  | (c) Thuê máy GPU theo giờ | Chọn được GPU mạnh, bật khi cần | Tốn tiền; audio nằm trên hạ tầng của bên cho thuê |
  | (d) Kết hợp: dev chạy CPU, test tích hợp và demo chạy GPU | Mỗi người tự dev được mà không cần GPU | Model khi dev nhỏ hơn model khi demo, chất lượng phiên âm khác nhau |

- Đề xuất: (d).
  - Khi dev: mỗi người chạy ai-service trên CPU với model nhỏ (`STT_MODEL=small`, kiểu tính `int8`) và file audio mẫu trong repo. Đủ để làm luồng, chưa dùng để đo chất lượng.
  - Test tích hợp, đo NFR-01 và NFR-03, demo: một máy GPU NVIDIA chung theo (a), hoặc (b) nếu trường cho dùng. Yêu cầu tối thiểu đề xuất là VRAM 8 GB để chạy Whisper large-v3 hoặc PhoWhisper cùng pyannote; con số này cần đo lại trên máy thật.
  - Dự phòng ngày demo: chuẩn bị sẵn cấu hình (c) và một cuộc họp `IMPORT` đã xử lý xong, để vẫn trình bày được biên bản và công việc nếu máy GPU lỗi.
- Chốt: (d) theo đề xuất, ngày 2026-12-13, chủ dự án xác nhận.
- Ảnh hưởng:
  - `.env.sample` để mặc định `STT_MODEL=small`, `STT_DEVICE=cpu`, `STT_COMPUTE_TYPE=int8` cho dev. Máy GPU dùng giá trị riêng trong `.env` của máy đó.
  - Repo có thư mục audio mẫu ngắn (tự ghi, không dùng cuộc họp thật) để dev và test.
  - Có file compose riêng cho máy GPU, bật GPU cho container ai-service. Các service khác vẫn chạy được trên máy không có GPU.
  - Kết quả đo NFR-01 và NFR-03 chỉ lấy trên máy GPU, không lấy trên cấu hình CPU khi dev.
  - Việc còn lại: chọn máy GPU chung. Nhóm cần cho biết thành viên nào có GPU NVIDIA, model GPU, VRAM bao nhiêu, và trường có máy GPU cho sinh viên dùng không. Khi có máy, ghi cấu hình máy vào `docs/local-development.md`.

## C15. Giá trị V01 đến V16 trong đặc tả use case

- Câu hỏi: Đặc tả use case cần các con số và quy tắc mà C01 đến C14 chưa chốt (OTP, giới hạn nhóm, thời lượng họp, người được xem, ngưỡng tập trung...). Dùng giá trị nào?
- Phương án: các giá trị đề xuất V01 đến V16 trong [use-cases/README.md](use-cases/README.md), hoặc nhóm sửa từng giá trị.
- Chốt: giữ nguyên V01 đến V16 theo đề xuất, ngày 2026-12-13, chủ dự án xác nhận.
- Ảnh hưởng:

  | Mã | Giá trị đã chốt |
  |---|---|
  | V01 | OTP 6 chữ số, hiệu lực 5 phút, sai tối đa 5 lần, gửi lại sau 60 giây, tối đa 5 lần gửi mỗi giờ cho một email |
  | V02 | Mật khẩu từ 8 ký tự, có cả chữ và số |
  | V03 | Đăng nhập sai 5 lần liên tiếp thì khóa tạm 15 phút |
  | V04 | Tối đa 50 thành viên một nhóm |
  | V05 | Mã mời 8 ký tự; lời mời email và mã mời hiệu lực 7 ngày |
  | V06 | Chủ trì bắt đầu họp được từ 30 phút trước giờ hẹn |
  | V07 | Cuộc họp dài tối đa 4 giờ, quá thì tự kết thúc |
  | V08 | File nhập mp3, wav, m4a, webm; tối đa 500 MB và 4 giờ |
  | V09 | Bộ đệm audio khi mất mạng 60 giây mỗi client |
  | V10 | Phiên âm và biên bản nháp: người được mời. Biên bản đã phát hành: mọi thành viên nhóm |
  | V11 | Tạo lại tóm tắt tối đa 5 lần một cuộc họp |
  | V12 | Gọi LLM khi phiên âm từ 50 từ trở lên |
  | V13 | Nhắc hạn một lần khi còn 24 giờ, một lần khi vừa quá hạn |
  | V14 | Mức Vừa: S1: nhắc sau 60 giây, cảnh báo sau thêm 120 giây. S2, S3 (camera): kéo dài 10 giây thì nhắc và cảnh báo cùng lúc, ở cả ba mức. S4: nhắc sau 5 phút, cảnh báo sau thêm 5 phút. Với S1, S4: mức Nhẹ nhân đôi, mức Chặt giảm một nửa. Sửa ngày 2026-12-23, chủ dự án xác nhận: trước đó S2, S3 dùng chung ngưỡng với S1 |
  | V15 | Hỏi đáp tối đa 20 câu mỗi người mỗi cuộc họp mỗi ngày; không lưu câu hỏi và câu trả lời |
  | V16 | Thông báo trong app lưu 90 ngày |

  - Các giá trị này đi vào cấu hình của service sở hữu (`application.yml` hoặc bảng cấu hình), không viết cứng rải rác trong code. Comment trong code trỏ về `C15 Vxx`.
  - V07, V14 và giới hạn của V08 được viết vào OpenAPI và `docs/architecture/focus-engine.md` khi tạo các file đó.

## C16. STT chạy trên laptop RTX 3050 của nhóm

- Thay [C14](#c14-máy-chạy-stt).
- Câu hỏi: C14 đề xuất máy GPU chung có VRAM 8 GB. Cả 4 máy của nhóm là laptop giống nhau: NVIDIA GeForce RTX 3050 Laptop, 4 GB VRAM, 16 GB RAM. `nvidia-smi` trên một máy ngày 2026-12-13 báo driver 566.07, CUDA 12.7. Chạy STT thế nào?
- Phương án:

  | Phương án | Được | Mất |
  |---|---|---|
  | (a) Giữ C14: dev chạy CPU, tìm máy 8 GB VRAM ở trường hoặc thuê | Chạy được model lớn nhất | Chưa có máy; phụ thuộc trường hoặc tốn tiền |
  | (b) Dùng chính 4 laptop: dev chạy GPU với model cỡ vừa, demo trên một laptop của nhóm | Có ngay, không tốn tiền, mọi người dev trên cấu hình giống máy demo | Model lớn có thể không vừa 4 GB VRAM; chất lượng phiên âm phụ thuộc kết quả đo |

- Chốt: (b), ngày 2026-12-13, chủ dự án xác nhận.
- Ảnh hưởng:
  - Khi dev: mỗi người chạy ai-service với `STT_DEVICE=cuda`, `STT_COMPUTE_TYPE=int8`. `.env.sample` để các giá trị này làm mặc định. Máy không có GPU NVIDIA đổi `STT_DEVICE=cpu` trong `.env` của máy đó.
  - Model chưa chốt. Nhóm đo trên laptop các ứng viên: Whisper `small`, Whisper `medium`, PhoWhisper-medium, và Whisper `large-v3` với `int8` để xem có vừa không. Tiêu chí theo thứ tự: vừa VRAM khi chạy cùng pyannote, đạt NFR-01, WER thấp nhất (NFR-03). Kết quả đo và model chốt ghi thành một mục mới trong decision log.
  - Đến khi có kết quả đo, `.env.sample` để `STT_MODEL=small`.
  - PhoWhisper phát hành ở định dạng Hugging Face Transformers. Phải chuyển sang định dạng CTranslate2 bằng `ct2-transformers-converter` thì faster-whisper mới dùng được. Script chuyển đặt trong `ai-service/scripts/`.
  - pyannote chỉ chạy ở chế độ `HOST_LOOPBACK`, `ROOM`, `IMPORT`. Biến `DIARIZATION_DEVICE` (`cuda` hoặc `cpu`) cho phép đẩy pyannote sang CPU khi STT và pyannote không vừa chung 4 GB VRAM.
  - Máy demo là một trong 4 laptop. Máy này chạy toàn bộ hệ thống, cắm sạc khi chạy, và không dùng để tham gia cuộc họp demo. Mức dùng RAM của toàn bộ hệ thống trên 16 GB được đo khi có file compose.
  - Đo NFR-01 và NFR-03 trên máy demo. Không đạt NFR-01 với model đủ chất lượng thì nhóm chọn model nhỏ hơn, hoặc thêm mục mới đề xuất sửa NFR-01.
  - Giữ từ C14: repo có thư mục audio mẫu ngắn (tự ghi, không dùng cuộc họp thật) để dev và test; có file compose riêng bật GPU cho container ai-service.
  - Dự phòng ngày demo giữ như C14: chuẩn bị cấu hình thuê GPU theo giờ và một cuộc họp `IMPORT` đã xử lý xong.
  - Việc còn lại: chọn laptop làm máy demo, ghi người giữ máy và địa chỉ trong mạng nhóm vào `docs/local-development.md`.

## C17. Bốn vai trò trong nhóm

- Câu hỏi: Nhóm chỉ có `OWNER` và `MEMBER`, trưởng nhóm không chia bớt việc quản lý được. Thêm vai trò nào, mỗi vai trò làm được gì?
- Chốt: bốn vai trò, ngày 2026-12-23, chủ dự án xác nhận.

  | Quyền | `OWNER` | `DEPUTY` | `SECRETARY` | `MEMBER` |
  |---|---|---|---|---|
  | Gán vai trò, chuyển quyền trưởng nhóm | Có | Không | Không | Không |
  | Mời người, quản lý mã mời | Có | Có | Không | Không |
  | Xóa người khỏi nhóm | Có | Chỉ `SECRETARY`, `MEMBER` | Không | Không |
  | Đổi cài đặt nhóm | Có | Có | Không | Không |
  | Duyệt, giao, sửa, hủy mọi việc của nhóm | Có | Có | Có | Chỉ việc liên quan tới mình |
  | Tạo cuộc họp, xem dữ liệu nhóm | Có | Có | Có | Có |

- Ảnh hưởng:
  - Nhóm vẫn có đúng một `OWNER` (BR-TEAM-01). Người mới vào nhóm là `MEMBER`; nhóm đã có không đổi vai trò của ai.
  - team-service thêm `PUT /api/v1/teams/{teamId}/members/{userId}/role` và Flyway V2. task-service coi `OWNER`, `DEPUTY`, `SECRETARY` là người quản lý việc.
  - Sửa và phát hành biên bản, sửa phiên âm vẫn chỉ của chủ trì cuộc họp (BR-SUM-02), kể cả với thư ký.
  - Thông báo về thành viên và việc mất người phụ trách vẫn chỉ gửi trưởng nhóm.

## C18. Gọi video ngay trong MeetMate

- Câu hỏi: C01 chọn chạy cạnh Meet, Zoom, Teams nên người dùng phải mở hai ứng dụng. MeetMate có tự làm cuộc gọi video không, và làm bằng gì?
- Phương án:

  | Phương án | Được | Mất |
  |---|---|---|
  | (a) Giữ C01 | Không thêm gì | Vẫn phải mở hai ứng dụng |
  | (b) LiveKit Cloud: máy của LiveKit chuyển tiếng và hình | Không cần máy chủ, IP công khai hay mở cổng; máy chạy backend không gánh video | Tiếng, hình đi qua dịch vụ ngoài; gói miễn phí có hạn mức |
  | (c) Tự chạy LiveKit trên máy của nhóm | Dữ liệu không qua bên thứ ba | Cần IP công khai, mở cổng UDP; laptop của nhóm không đủ băng thông gửi lên |

- Chốt: (b), ngày 2026-12-23, chủ dự án xác nhận. Vẫn giữ cách họp cũ bằng link ngoài; chủ trì chọn cho từng cuộc họp.
- Ảnh hưởng:
  - `meetings.call_mode` có hai giá trị: `IN_APP` (trong MeetMate) và `EXTERNAL` (link ngoài hoặc họp trực tiếp). Form tạo họp chọn sẵn `IN_APP`. Cuộc họp đã có và bản desktop cũ không gửi trường này là `EXTERNAL`.
  - `IN_APP` luôn thu âm `PER_DEVICE` và không có link họp ngoài. Đổi `callMode` thì `termsVersion` tăng (BR-MEET-05).
  - meeting-service cấp vé vào phòng gọi, hạn 10 phút, qua `POST /meetings/{meetingId}/call-token`. Vé chỉ mang mã người dùng và mã cuộc họp, không mang tên, email hay tiêu đề. Khóa LiveKit chỉ nằm ở meeting-service.
  - Desktop nối thẳng tới LiveKit. Tiếng, hình không đi qua Gateway. Phiên âm vẫn đi đường cũ `/ws/audio` tới ai-service (C03), LiveKit không phiên âm.
  - Một nút mic điều khiển cả cuộc gọi và phiên âm. Mic bật khi vào phòng, camera tắt cho tới khi người dùng bấm.
  - Gọi được từ lúc vào phòng, kể cả khi chưa bắt đầu hoặc đang tạm dừng ghi. Phiên âm chỉ chạy khi `LIVE`.
  - Chỉ chia sẻ được cả màn hình, không chọn từng cửa sổ, để tên cửa sổ không rời main process (BR-FOCUS-01).
  - Không ghi hình cuộc gọi, không có chat hay phòng nhỏ.
  - Cuộc họp kết thúc, bị hủy, hoặc một người bị xóa khỏi nhóm thì meeting-service báo LiveKit ngắt. Lệnh này lỗi thì chỉ ghi log, không chặn việc kết thúc họp.
  - LiveKit lỗi hoặc hết hạn mức thì cuộc gọi không chạy, phòng họp, phiên âm và giám sát vẫn chạy.
  - Bổ sung C06: ở cuộc họp `IN_APP`, người trong phòng thấy hình camera của người đã bấm bật camera trong cuộc gọi. Vẫn không ai thấy ai đang mất tập trung. Hình dùng để giám sát vẫn chỉ xử lý trên máy (P14).
  - Giới hạn: vé đã cấp còn dùng được tối đa 10 phút. LiveKit Cloud thu hồi vé của người bị đưa ra khỏi phòng; với cuộc họp vừa kết thúc, desktop tự ngắt và không xin vé mới được.
