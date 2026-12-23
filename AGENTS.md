# Hướng dẫn cho AI agent

File này dành cho AI agent (Claude Code, Cursor, Copilot, Codex) khi sửa code trong repo MeetMate. Quy trình nhánh, commit và PR của cả nhóm nằm ở [WORKFLOW.md](WORKFLOW.md).

## Đọc tài liệu trước khi code

Bốn người dùng bốn AI agent khác nhau trên cùng một hệ thống. Code chỉ khớp nhau khi mọi agent đọc cùng tài liệu và hiểu cùng một luồng. Agent không được code chỉ dựa vào tên use case, tên endpoint hay code có sẵn.

Đọc trọn từng file, không đọc lướt mục lục hay chỉ đọc đoạn tìm thấy bằng grep. File dài thì đọc nhiều lần cho đến hết.

### Bước 1: Tài liệu chung

Đọc một lần ở đầu mỗi phiên làm việc, trước việc đầu tiên.

| File | Lấy gì |
|---|---|
| [SYSTEM-OVERVIEW.md](SYSTEM-OVERVIEW.md) | Actor, quy trình nghiệp vụ, danh mục service, các luồng chính (mục 8), máy trạng thái (mục 9) |
| [COMMON-ARCHITECTURE.md](COMMON-ARCHITECTURE.md) | Nguyên tắc P1 đến P13, phân lớp, template code, S2S, Kafka, checklist mục 24, anti-pattern mục 25 |
| [docs/project-clarifications.md](docs/project-clarifications.md) | Quyết định C01 đến C18. Quyết định ở đây thắng mọi tài liệu khác |
| [docs/use-cases/README.md](docs/use-cases/README.md) | Quy ước chung cho mọi use case, mã lỗi dùng chung, màn hình, giá trị V01 đến V16, bảng service sở hữu use case |
| [docs/api/README.md](docs/api/README.md) | Quy ước REST, route Gateway, REST nội bộ, phần đã đổi so với SYSTEM-OVERVIEW |
| [docs/kafka/events.md](docs/kafka/events.md) (mục "Quy ước chung", "Bảng topic") và [docs/kafka/flows.md](docs/kafka/flows.md) | Envelope, dedup, DLQ, ai phát, ai nghe |
| [docs/database/README.md](docs/database/README.md) | Quy ước bảng, khóa, cột chung |
| [docs/architecture/service-skeleton.md](docs/architecture/service-skeleton.md) | Khung code đã có, chỗ thêm nghiệp vụ |
| [docs/architecture/desktop.md](docs/architecture/desktop.md) | Bắt buộc khi sửa `desktop-app` |
| [docs/architecture/focus-engine.md](docs/architecture/focus-engine.md), [docs/ai](docs/ai/README.md) | Bắt buộc khi sửa giám sát tập trung hoặc ai-service |

### Bước 2: Tài liệu của việc đang làm

1. Xác định phần đang sửa thuộc thư mục nào: một service, `desktop-app` hay `infrastructure`.
2. Đọc `TIEN-DO.md` ở gốc thư mục đó: việc nền (mã `NEN-...`), use case, trạng thái, việc nền phải xong trước.
3. Đọc hết đặc tả use case trong docs/use-cases: luồng chính, mọi luồng thay thế `A`, mọi ngoại lệ `E`, mọi quy tắc `BR`. Use case nhắc tới use case khác thì đọc cả use case đó.
4. Đọc phần OpenAPI của mọi endpoint use case dùng. Gồm endpoint của service mình và endpoint `/internal/**` của service mình gọi tới.
5. Đọc payload trong docs/kafka/events.md của mọi topic use case phát hoặc nghe, kèm file mẫu trong docs/kafka/samples.
6. Đọc `init.sql` và README trong docs/database của service: bảng, ràng buộc, chỉ mục, trạng thái hợp lệ.
7. Đọc code đang có của service ở chỗ sắp sửa, và code của bên gọi hoặc bên nhận nếu đã có.

### Bước 3: Dựng lại luồng trước khi code

Trước khi sửa file code đầu tiên, agent viết cho người dùng bản luồng ngắn gồm:

| Mục | Nội dung |
|---|---|
| Luồng | Các bước từ desktop qua Gateway tới service, các service gọi nhau, sự kiện phát ra, ai nghe, kết quả về desktop |
| Trạng thái | Trạng thái của thực thể trước và sau, theo máy trạng thái ở SYSTEM-OVERVIEW mục 9 |
| Lỗi | Mã lỗi của từng ngoại lệ `E`, lấy theo OpenAPI |
| Quy tắc | Các `BR` và `Cxx` code phải theo |
| Nguồn | Tên file và mục đã đọc cho từng ý trên |
| Phụ thuộc | Việc nền hoặc service chưa có, sẽ dùng mock gì |

Người dùng đồng ý bản luồng thì mới code. Sửa nhỏ không đổi luồng (sửa chữ, đổi tên biến, sửa test) thì bỏ qua bước này.

### Khi tài liệu lệch nhau

Thứ tự ưu tiên theo mục 1 COMMON-ARCHITECTURE: docs/project-clarifications.md, rồi tài liệu yêu cầu gốc, rồi hợp đồng đã chốt (OpenAPI, Kafka contract, DDL), cuối cùng là kế hoạch cũ. Ví dụ: mục 17 COMMON-ARCHITECTURE viết cho Next.js, còn desktop dùng Vite và React Router theo C10.

Lệch mà thứ tự trên không giải quyết được, hoặc tài liệu thiếu chỗ cần code, thì agent dừng và hỏi người dùng. Agent không tự chọn một bên, không tự thêm trường, endpoint, topic hay trạng thái ngoài hợp đồng. Hợp đồng cần đổi thì sửa tài liệu trong cùng thay đổi với code, và báo người phụ trách service bị ảnh hưởng.

### Phụ thuộc chưa có

Use case có cột "Cần nền" chưa `Đã merge` thì báo người dùng trước khi code. Phần chưa có thì dùng mock sinh từ OpenAPI hoặc message mẫu ở docs/kafka/samples.

## Sau khi code

Cập nhật `TIEN-DO.md` của thư mục vừa sửa, trong cùng commit với code:

| Mục | Sửa gì |
|---|---|
| Checklist của việc nền | Đánh `[x]` cho mục đã code xong và đã kiểm bằng test hoặc chạy thử. Mục mới làm một phần thì để `[ ]`, ghi phần còn thiếu vào Nhật ký |
| Bảng trạng thái | Đổi sang `Đang làm` khi bắt đầu, `Chờ review` khi mở PR. Chỉ ghi `Đã merge` khi người dùng báo PR đã merge |
| Bảng use case | Đổi trạng thái của dòng use case vừa làm theo cùng quy tắc |
| Nhật ký | Thêm một dòng ở cuối bảng: ngày, người làm, mã việc, phần đã làm và lệnh đã chạy để kiểm |

Sửa code ở nhiều thư mục thì cập nhật TIEN-DO.md của từng thư mục.

Không đánh dấu xong khi chưa chạy build hoặc test của phần đó (bảng "Kiểm tra trước khi mở PR" trong WORKFLOW.md). Chưa chạy được thì ghi lý do vào Nhật ký.

## Việc nền

Việc nền là phần không thuộc một use case cụ thể nhưng use case khác cần: API nội bộ, consumer Kafka dùng chung, khung desktop, CI, hạ tầng. Việc nền không có dòng trên file chia việc, chỉ theo dõi ở TIEN-DO.md.

| Thư mục | Người phụ trách | Mã việc nền |
|---|---|---|
| [api-gateway](api-gateway/TIEN-DO.md) | Duy | NEN-GW-01 đến NEN-GW-04 |
| [meeting-service](meeting-service/TIEN-DO.md) | Duy | NEN-MEET-01, NEN-MEET-02 |
| [task-service](task-service/TIEN-DO.md) | Duy | NEN-TASK-01, NEN-TASK-02 |
| [infrastructure](infrastructure/TIEN-DO.md) | Minh | NEN-INFRA-01, NEN-INFRA-02 |
| [auth-service](auth-service/TIEN-DO.md) | Minh | NEN-AUTH-01 |
| [team-service](team-service/TIEN-DO.md) | Minh | NEN-TEAM-01 |
| [notification-service](notification-service/TIEN-DO.md) | Minh | NEN-NOTI-01 |
| [ai-service](ai-service/TIEN-DO.md) | Nam | NEN-AI-01 đến NEN-AI-03 |
| [focus-service](focus-service/TIEN-DO.md) | Trường | NEN-FOCUS-01 |
| [desktop-app](desktop-app/TIEN-DO.md) | Trường | NEN-DESK-01 đến NEN-DESK-05 |

Việc nền của ai thì người đó làm. Agent đang làm cho một người mà cần việc nền của người khác thì không tự code phần đó. Agent báo người dùng và dùng mock trong lúc chờ.

## Quy ước khác

- Commit theo WORKFLOW.md, mã việc nền dùng như mã việc: `feat(meeting): NEN-MEET-01 nghe team.member-removed`.
- Tài liệu và comment viết bằng tiếng Việt, như phần còn lại của repo.
- Không log mật khẩu, OTP, token, nội dung phiên âm hay biên bản (P13).
