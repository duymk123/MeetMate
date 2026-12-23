# MeetMate

Ứng dụng desktop trợ lý họp nhóm. MeetMate phiên âm cuộc họp tiếng Việt, dùng AI tóm tắt nội dung, rút ra danh sách công việc và nhắc thành viên đang làm việc riêng trong lúc họp.

Đề tài: Xây dựng ứng dụng Desktop trợ lý họp nhóm thông minh: tóm tắt nội dung, trích xuất công việc và cảnh báo làm việc riêng bằng AI.

> Trạng thái: đang thiết kế. Repo hiện có tài liệu kiến trúc và tổng quan hệ thống, chưa có code. Các lệnh ở mục "Chạy dự án" là lệnh dự kiến, dùng được sau khi xong giai đoạn 1 của [lộ trình](#lộ-trình).

---

## Mục lục

- [Tính năng](#tính-năng)
- [Cách MeetMate hoạt động](#cách-meetmate-hoạt-động)
- [Kiến trúc](#kiến-trúc)
- [Thành phần và cổng](#thành-phần-và-cổng)
- [Tech stack](#tech-stack)
- [Cấu trúc repository](#cấu-trúc-repository)
- [Chạy dự án](#chạy-dự-án)
- [Lệnh hữu ích](#lệnh-hữu-ích)
- [Tài liệu](#tài-liệu)
- [Quy ước làm việc](#quy-ước-làm-việc)
- [Lộ trình](#lộ-trình)

---

## Tính năng

| Nhóm | Người dùng làm được gì |
|---|---|
| Nhóm và lịch họp | Tạo nhóm, mời thành viên bằng email hoặc mã mời, lên lịch họp kèm chương trình |
| Phiên âm trực tiếp | Xem lời nói của từng người hiện thành chữ ngay trong lúc họp, có tên người nói |
| Biên bản AI | Nhận biên bản nháp sau họp gồm chủ đề, quyết định, vấn đề còn mở; chủ trì sửa rồi phát hành; xuất Markdown, DOCX, PDF |
| Công việc AI | Nhận danh sách việc AI rút ra từ cuộc họp, kèm người phụ trách, hạn và đoạn phiên âm làm bằng chứng; chủ trì duyệt trước khi giao |
| Theo dõi công việc | Cập nhật trạng thái, xem việc của mình và của nhóm, nhận nhắc khi gần hạn |
| Cảnh báo làm việc riêng | Được nhắc riêng khi mở ứng dụng giải trí, rời máy hoặc không nhìn màn hình lâu; chủ trì xem báo cáo mức tập trung; người bị cảnh báo giải trình được |
| Nhập file ghi âm | Tải file ghi âm có sẵn lên để lấy phiên âm, biên bản, công việc |

Giám sát tập trung chạy ngay trên máy người tham gia. Mặc định MeetMate chỉ theo dõi ứng dụng đang mở và thời gian không tương tác; camera chỉ dùng khi chủ trì bật cho cuộc họp đó. Ảnh camera và tên cửa sổ không gửi lên server; server chỉ nhận loại tín hiệu, thời điểm và thời lượng. Người tham gia phải đồng ý điều khoản ghi âm và giám sát trước mỗi cuộc họp.

## Cách MeetMate hoạt động

Nhóm gọi video ngay trong MeetMate, hoặc họp trên Google Meet, Zoom, Teams, họp trực tiếp và mỗi thành viên mở MeetMate chạy song song. Chủ trì chọn khi tạo cuộc họp. Cuộc gọi trong MeetMate đi qua LiveKit Cloud, không ghi hình.

1. Chủ trì lên lịch cuộc họp trong MeetMate và mời thành viên.
2. Thành viên mở cuộc họp trên MeetMate, đồng ý điều khoản, vào phòng.
3. Chủ trì bấm bắt đầu. Mặc định mỗi máy gửi âm thanh mic lên server, server phiên âm và đẩy chữ về cho cả nhóm. Có người không cài MeetMate thì chủ trì chọn chế độ thu âm thanh hệ thống trên máy mình.
4. Nếu cuộc họp bật giám sát, MeetMate nhắc riêng người đang làm việc riêng. Kéo dài quá ngưỡng thì chủ trì thấy số người đang mất tập trung, không thấy tên. Chi tiết từng người chỉ có trong báo cáo sau họp.
5. Chủ trì bấm kết thúc. AI tạo biên bản nháp và danh sách việc gợi ý.
6. Chủ trì duyệt việc, sửa và phát hành biên bản. Cả nhóm nhận biên bản và việc được giao.

Mô tả đầy đủ quy trình, actor và use case nằm trong [SYSTEM-OVERVIEW.md](SYSTEM-OVERVIEW.md).

## Kiến trúc

Microservice theo [COMMON-ARCHITECTURE.md](COMMON-ARCHITECTURE.md): mỗi service một database, client chỉ gọi qua API Gateway, Keycloak giữ tài khoản, service trao đổi sự kiện qua Kafka với outbox.

```mermaid
flowchart LR
    DESK[MeetMate Desktop<br/>Electron + React] -->|REST, WebSocket| GW[API Gateway]
    GW --> AUTH[auth]
    GW --> TEAM[team]
    GW --> MEET[meeting]
    GW --> TASK[task]
    GW --> FOCUS[focus]
    GW --> NOTI[notification<br/>hub realtime]
    GW --> AI[ai-service<br/>Python]
    AUTH --> KC[(Keycloak)]
    AI --> LLM[Dịch vụ LLM]
    AI --> S3[(MinIO)]
    MEET & TASK & FOCUS & AI & TEAM -->|Outbox| BUS{{Kafka}}
    BUS --> NOTI & AI & MEET & TASK & FOCUS
    NOTI --> SMTP[SMTP]
```

| Service | Phụ trách |
|---|---|
| api-gateway | Điểm vào duy nhất, kiểm JWT, route REST và WebSocket |
| auth-service | Đăng ký, đăng nhập, hồ sơ; đứng trước Keycloak |
| team-service | Nhóm, thành viên, lời mời, chính sách giám sát mặc định |
| meeting-service | Cuộc họp, người tham gia, đồng ý điều khoản, biên bản |
| ai-service | Nhận audio, phiên âm, lưu file audio, tóm tắt và trích xuất công việc bằng LLM |
| task-service | Công việc, người phụ trách, hạn, nhắc hạn |
| focus-service | Phiên giám sát, cảnh báo, giải trình, báo cáo tập trung |
| notification-service | Thông báo trong ứng dụng, email, đẩy realtime qua STOMP |

## Thành phần và cổng

| Thành phần | Cổng host |
|---|---|
| Desktop renderer (dev) | 5173 |
| API Gateway | 8080 |
| auth-service | 8081 |
| team-service | 8082 |
| meeting-service | 8083 |
| task-service | 8084 |
| focus-service | 8085 |
| notification-service | 8086 |
| ai-service | 8087 |
| Keycloak | 8180 |
| Kafka (host) / (Docker) | 29092 / `kafka:9092` |
| Kafka UI | 8089 |
| Mailpit SMTP / Web | 1025 / 8025 |
| MinIO API / Console | 9000 / 9001 |
| MySQL auth, team, meeting, task, focus, notification, ai | 33101 đến 33107 |

## Tech stack

| Tầng | Công nghệ |
|---|---|
| Desktop | Electron, electron-vite, React 19, TypeScript, Tailwind CSS 4, shadcn/ui, TanStack Query, React Hook Form + Zod |
| Xử lý trên máy | MediaPipe Tasks Vision (khuôn mặt, hướng đầu), theo dõi cửa sổ foreground và thời gian rảnh tay |
| Backend | Java 21, Spring Boot 3.5, Spring Cloud Gateway, Spring Security OAuth2 Resource Server, Spring Data JPA, Flyway |
| AI | Python, FastAPI, faster-whisper (PhoWhisper hoặc Whisper, cỡ model chốt sau khi đo theo C16), Silero VAD, pyannote.audio, lớp LLM provider đổi được |
| Dữ liệu | MySQL 8.4 (mỗi service một DB), MinIO cho audio |
| Messaging | Kafka (KRaft), Spring Kafka, aiokafka |
| Identity | Keycloak 26 |
| Hạ tầng | Docker, Docker Compose v2, Mailpit khi dev |

## Cấu trúc repository

```text
MeetMate/
├── api-gateway/
├── auth-service/
├── team-service/
├── meeting-service/
├── task-service/
├── focus-service/
├── notification-service/
├── ai-service/               # Python FastAPI
├── desktop-app/              # Electron + React
├── infrastructure/           # Kafka topic, Keycloak realm, MinIO bucket
├── docs/                     # OpenAPI, Kafka, database, use case, AI prompt, decision log
├── docker-compose.yml        # chạy toàn bộ
├── docker-compose.local.yml  # chỉ hạ tầng, service chạy bằng IDE
├── docker-compose.gpu.yml    # thêm GPU cho ai-service (C16)
├── .env.sample
├── COMMON-ARCHITECTURE.md
├── SYSTEM-OVERVIEW.md
├── WORKFLOW.md
└── README.md
```

Các service đã có khung chạy được nhưng chưa có nghiệp vụ. Khung gồm gì và thêm code vào đâu: [docs/architecture/service-skeleton.md](docs/architecture/service-skeleton.md). `desktop-app/` đã có khung (cửa sổ, cấu hình bảo mật, router, layout); cách gắn màn hình mới ở [desktop-app/AGENTS.md](desktop-app/AGENTS.md).

## Chạy dự án

### Yêu cầu

| Công cụ | Ghi chú |
|---|---|
| Docker Desktop (Compose v2) | Chạy hạ tầng và các service |
| JDK 21 | Build và chạy service Java bằng IDE |
| Node.js 22.22 trở lên | Chạy ứng dụng desktop (React Router 8 cần bản này) |
| Python 3.11 | Chạy ai-service ngoài Docker |
| GPU NVIDIA | Laptop của nhóm có RTX 3050 4 GB (C16). Docker Desktop dùng GPU qua WSL 2. Không có GPU thì faster-whisper chạy CPU |

### Cấu hình

Sao chép file biến môi trường mẫu rồi điền giá trị:

```powershell
Copy-Item .env.sample .env
```

| Biến | Dùng cho |
|---|---|
| `LLM_PROVIDER`, `LLM_API_KEY`, `LLM_MODEL` | ai-service gọi LLM |
| `STT_MODEL`, `STT_DEVICE`, `STT_COMPUTE_TYPE`, `DIARIZATION_DEVICE` | Model phiên âm và nơi chạy. Mặc định `small`, `cuda`, `int8`, `cuda` (C16); model đổi khi nhóm chốt. Máy không có GPU NVIDIA đặt `cpu` |
| `MINIO_ROOT_USER`, `MINIO_ROOT_PASSWORD` | MinIO |
| `HF_TOKEN` | Tải model tách người nói pyannote (chế độ `HOST_LOOPBACK`, `ROOM`, `IMPORT`) |
| `VITE_API_BASE_URL` | Desktop gọi Gateway, mặc định `http://localhost:8080` |

`.env` không được commit. Không đưa API key thật vào `.env.sample`.

### Chạy toàn bộ bằng Docker

```powershell
docker compose -f docker-compose.yml -f docker-compose.gpu.yml up -d --build
```

Máy không có GPU NVIDIA bỏ `-f docker-compose.gpu.yml`.

Sau đó chạy ứng dụng desktop:

```powershell
npm --prefix desktop-app install
```

```powershell
npm --prefix desktop-app run dev
```

### Chạy service bằng IDE

Bật hạ tầng (Kafka, Keycloak, Mailpit, MinIO, 7 MySQL):

```powershell
docker compose -f docker-compose.local.yml up -d
```

Chạy một service Java:

```powershell
.\mvnw.cmd -pl meeting-service spring-boot:run
```

Chạy ai-service:

```powershell
cd ai-service; python -m venv .venv; .\.venv\Scripts\Activate.ps1; pip install -r requirements.txt; uvicorn app.main:app --port 8087 --reload
```

Không chạy `docker-compose.yml` và `docker-compose.local.yml` cùng lúc vì trùng cổng.

### Tài khoản demo

Realm Keycloak `meetmate` import sẵn một user cho mỗi vai trò (`USER`, `ADMIN`). Tên đăng nhập và mật khẩu demo ghi trong [docs/local-development.md](docs/local-development.md#tài-khoản-demo), chỉ dùng khi dev.

## Lệnh hữu ích

| Việc | Lệnh |
|---|---|
| Xem trạng thái container | `docker compose ps` |
| Xem log một service | `docker compose logs -f meeting-service` |
| Xem log tạo topic Kafka | `docker compose logs kafka-init` |
| Dừng, giữ dữ liệu | `docker compose down` |
| Dừng, xóa sạch dữ liệu | `docker compose down -v` |
| Build mọi module Java | `.\mvnw.cmd clean package` |
| Kiểm tra desktop | `npm --prefix desktop-app run lint` và `npm --prefix desktop-app run build` |
| Đóng gói bộ cài Windows | `npm --prefix desktop-app run dist` |

| Công cụ dev | Địa chỉ |
|---|---|
| Keycloak admin | http://localhost:8180 |
| Kafka UI | http://localhost:8089 |
| Mailpit (xem email) | http://localhost:8025 |
| MinIO console | http://localhost:9001 |

## Tài liệu

| File | Nội dung |
|---|---|
| [SYSTEM-OVERVIEW.md](SYSTEM-OVERVIEW.md) | Bài toán, actor, kiến trúc, luồng xử lý, máy trạng thái, danh sách use case, câu hỏi cần chốt |
| [COMMON-ARCHITECTURE.md](COMMON-ARCHITECTURE.md) | Quy ước kiến trúc và code dùng chung: phân lớp backend, bảo mật, REST, Kafka, Docker, checklist |
| [WORKFLOW.md](WORKFLOW.md) | Quy trình Git của nhóm: nhánh `dev/<tên>`, commit, pull request, review, merge, cài đặt GitHub |
| [docs/project-clarifications.md](docs/project-clarifications.md) | Decision log: C01 đến C18 đã chốt (C16 thay C14, C18 thay C01) |
| [docs/use-cases/](docs/use-cases/README.md) | Đặc tả 57 use case theo 9 nhóm chức năng, danh sách màn hình, mã lỗi dùng chung |
| [docs/api/](docs/api/README.md) | OpenAPI 3.0.3 của 7 service, quy ước REST, route Gateway, giao thức WebSocket |
| [docs/kafka/](docs/kafka/events.md) | Hợp đồng 29 topic Kafka, sơ đồ luồng, file mẫu JSON |
| [docs/database/](docs/database/README.md) | DDL, ERD, ràng buộc, thời gian lưu của 7 database |
| [docs/ai/](docs/ai/README.md) | Prompt tóm tắt, trích xuất việc, hỏi đáp; JSON schema đầu ra; cách đánh giá; cuộc họp mẫu |
| [docs/architecture/desktop.md](docs/architecture/desktop.md) | Desktop app: process, bảo mật Electron, IPC, đăng nhập, thu âm, deep link `meetmate://`, đóng gói |
| [docs/architecture/focus-engine.md](docs/architecture/focus-engine.md) | Focus engine trên desktop: tín hiệu S1 đến S4, bộ đếm và ngưỡng, danh mục ứng dụng, tỉ lệ tập trung, quyền riêng tư |
| [docs/plans/phase-1.md](docs/plans/phase-1.md) | Kế hoạch giai đoạn 1: phạm vi, chia việc 4 người, mốc, kiểm chứng, bảng đối chiếu với code |
| [docs/architecture/service-skeleton.md](docs/architecture/service-skeleton.md) | Khung code của các service: package, bảo mật, Kafka, outbox, migration, seed |
| [docs/local-development.md](docs/local-development.md) | Chạy trên máy dev: hai cách chạy, biến môi trường, Keycloak, tài khoản demo, kiểm hệ thống, GPU laptop và máy demo, lỗi hay gặp |

## Quy ước làm việc

- Đọc [COMMON-ARCHITECTURE.md](COMMON-ARCHITECTURE.md) trước khi viết code.
- Hợp đồng trước, code sau: sửa OpenAPI, Kafka contract hoặc migration trong cùng thay đổi với code.
- Quyết định mới ghi vào decision log với mã `Cxx`; comment trong code trỏ về mã đó.
- Không commit `.env`, API key, file audio hay dữ liệu cuộc họp thật.
- Mỗi người làm trên một nhánh cố định `dev/<tên>`, xong mỗi việc thì mở pull request vào `main`. Trưởng nhóm review mọi PR; không ai tự approve PR của mình. Chi tiết ở [WORKFLOW.md](WORKFLOW.md).
- Mỗi service, `desktop-app` và `infrastructure` có `TIEN-DO.md` ghi việc nền, use case và phần code đã làm. AI agent đọc [AGENTS.md](AGENTS.md) và cập nhật file này sau mỗi lần code.

## Lộ trình

| Giai đoạn | Nội dung | Trạng thái |
|---|---|---|
| 0. Thiết kế | Kiến trúc chung, tổng quan hệ thống, decision log C01 đến C16, đặc tả 57 use case. Hợp đồng: OpenAPI, Kafka, database, prompt AI. Kiến trúc: focus engine, desktop, hướng dẫn chạy local | Đang làm (các bản nháp đã có; còn đo model STT và chọn máy demo) |
| 1. Nền | Khung repo, Docker Compose, Keycloak, Gateway, auth, team, đăng nhập trên desktop | Đã có [kế hoạch](docs/plans/phase-1.md) và khung service, chưa có nghiệp vụ |
| 2. Họp và phiên âm | meeting-service, phiên âm trực tiếp, hub realtime | Chưa bắt đầu |
| 3. Biên bản và công việc | Tóm tắt, trích xuất công việc, duyệt và giao việc | Chưa bắt đầu |
| 4. Tập trung | Theo dõi trên máy, cảnh báo, báo cáo, giải trình | Chưa bắt đầu |
| 5. Hoàn thiện | Email, nhắc hạn, xuất biên bản, nhập file, quản trị, đóng gói bộ cài | Chưa bắt đầu |
