# MeetMate: Tổng quan hệ thống

Đề tài: Xây dựng ứng dụng Desktop trợ lý họp nhóm thông minh: tóm tắt nội dung, trích xuất công việc và cảnh báo làm việc riêng bằng AI.

| Mục | Giá trị |
|---|---|
| Tên sản phẩm | MeetMate |
| Phiên bản tài liệu | 0.5 (đã cập nhật theo C01 đến C18) |
| Ngày lập | 2026-12-13 |
| Khung kiến trúc | [COMMON-ARCHITECTURE.md](COMMON-ARCHITECTURE.md) |
| Decision log | [docs/project-clarifications.md](docs/project-clarifications.md) |
| Tài liệu tiếp theo | Đặc tả hệ thống (use case chi tiết, OpenAPI, Kafka contract, DDL) |

Tài liệu này mô tả bố cục chung của MeetMate: bài toán, actor, kiến trúc, danh mục service, luồng chính, máy trạng thái và danh sách use case. Mọi quy ước kỹ thuật (phân lớp backend, bảo mật, REST, Kafka, Docker) theo COMMON-ARCHITECTURE. Chỗ nào MeetMate làm khác, tài liệu ghi mã quyết định `Cxx` trong decision log. Mục 15 liệt kê các quyết định đã chốt.

---

## Mục lục

1. [Giới thiệu](#1-giới-thiệu)
2. [Actor và hệ thống ngoài](#2-actor-và-hệ-thống-ngoài)
3. [Quy trình nghiệp vụ chính](#3-quy-trình-nghiệp-vụ-chính)
4. [Kiến trúc tổng thể](#4-kiến-trúc-tổng-thể)
5. [Ứng dụng desktop](#5-ứng-dụng-desktop)
6. [Danh mục service](#6-danh-mục-service)
7. [Giao tiếp giữa các thành phần](#7-giao-tiếp-giữa-các-thành-phần)
8. [Các luồng xử lý chính](#8-các-luồng-xử-lý-chính)
9. [Máy trạng thái](#9-máy-trạng-thái)
10. [Mô hình dữ liệu mức khái niệm](#10-mô-hình-dữ-liệu-mức-khái-niệm)
11. [Use case](#11-use-case)
12. [Yêu cầu phi chức năng](#12-yêu-cầu-phi-chức-năng)
13. [Cấu trúc repository](#13-cấu-trúc-repository)
14. [Lộ trình triển khai](#14-lộ-trình-triển-khai)
15. [Quyết định đã chốt](#15-quyết-định-đã-chốt)
16. [Bộ tài liệu đặc tả sẽ viết](#16-bộ-tài-liệu-đặc-tả-sẽ-viết)

---

## 1. Giới thiệu

### 1.1. Bài toán

Một buổi họp nhóm thường gặp ba vấn đề:

1. Không ai ghi biên bản, hoặc biên bản thiếu ý. Người vắng mặt không biết nhóm đã chốt gì.
2. Việc được giao bằng lời ("Nam làm phần báo cáo, thứ Sáu nộp") rồi bị quên vì không ai ghi lại người làm và hạn.
3. Thành viên làm việc riêng trong lúc họp (lướt mạng xã hội, xem video, rời máy). Chủ trì không biết ai đang theo dõi.

MeetMate chạy trên máy tính của từng thành viên. Ứng dụng nghe cuộc họp, phiên âm, tóm tắt, rút ra danh sách công việc và nhắc người đang mất tập trung.

### 1.2. Mục tiêu

| Mã | Mục tiêu | Kết quả người dùng nhận được |
|---|---|---|
| G1 | Phiên âm cuộc họp tiếng Việt theo thời gian thực | Bản phiên âm hiện trên màn hình trong lúc họp, có tên người nói |
| G2 | Tóm tắt nội dung bằng AI | Biên bản gồm chủ đề đã bàn, quyết định đã chốt, vấn đề còn mở |
| G3 | Trích xuất công việc bằng AI | Danh sách việc có người phụ trách, hạn, trích đoạn làm bằng chứng; chủ trì duyệt trước khi giao |
| G4 | Cảnh báo làm việc riêng | Người tham gia được nhắc riêng; chủ trì xem báo cáo mức tập trung sau họp |
| G5 | Quản lý nhóm, lịch họp, công việc sau họp | Một nơi xem lịch họp, biên bản và tiến độ việc của nhóm |

### 1.3. Phạm vi

Trong phạm vi:

- Ứng dụng desktop chạy trên Windows cho thành viên và chủ trì (C09).
- Backend gồm các service theo COMMON-ARCHITECTURE và một service AI viết bằng Python.
- Bốn cách đưa âm thanh vào hệ thống, chủ trì chọn cho từng cuộc họp (C02): mỗi thành viên gửi mic của mình, máy chủ trì thu cả âm thanh hệ thống, một máy thu âm cả phòng họp, hoặc nhập file ghi âm có sẵn.
- Gọi video ngay trong MeetMate qua LiveKit Cloud, hoặc họp trên Google Meet, Zoom, Teams, họp trực tiếp và để MeetMate chạy song song; chủ trì chọn cho từng cuộc họp (C18).
- Giám sát tập trung xử lý ngay trên máy người tham gia, chỉ gửi sự kiện lên server.

Ngoài phạm vi (giai đoạn đầu):

- Không ghi hình cuộc gọi, không có chat hay phòng nhỏ trong cuộc gọi (C18).
- Không gọi API riêng của Zoom, Meet, Teams.
- Không đồng bộ Google Calendar hay Outlook (C12).
- Bản macOS làm sau (C09).
- Không dùng dữ liệu giám sát để chấm điểm hay xử phạt tự động. Hệ thống chỉ nhắc và báo cáo, con người quyết định.
- Không có bản web và bản di động.

### 1.4. Thuật ngữ

| Thuật ngữ | Nghĩa trong MeetMate |
|---|---|
| Nhóm (team) | Tập hợp người dùng họp với nhau thường xuyên, có trưởng nhóm |
| Cuộc họp (meeting) | Một buổi họp thuộc một nhóm, có chủ trì, người tham gia, thời gian |
| Chủ trì (host) | Người tạo hoặc điều hành cuộc họp, có quyền bắt đầu, kết thúc, duyệt biên bản |
| Phiên âm (transcript) | Văn bản chuyển từ lời nói, chia thành từng đoạn (segment) có người nói và mốc thời gian |
| Biên bản (minutes) | Bản tóm tắt cuộc họp do AI tạo, chủ trì chỉnh sửa và phát hành |
| Công việc gợi ý | Việc do AI rút ra từ phiên âm, chưa được chủ trì duyệt |
| Phiên giám sát (focus session) | Khoảng thời gian một người tham gia bật giám sát trong một cuộc họp |
| Tín hiệu (signal) | Một dấu hiệu mất tập trung do client phát hiện, ví dụ đang mở ứng dụng giải trí |
| Cảnh báo (warning) | Bản ghi gửi lên server khi tín hiệu vượt ngưỡng và kéo dài |
| STT | Speech-to-text, chuyển giọng nói thành văn bản |
| LLM | Mô hình ngôn ngữ lớn dùng để tóm tắt và trích xuất |
| VAD | Voice activity detection, phát hiện đoạn có tiếng nói để cắt audio |

---

## 2. Actor và hệ thống ngoài

### 2.1. Actor là người

| Actor | Mô tả | Lưu ở đâu |
|---|---|---|
| Khách | Người chưa đăng nhập, chỉ đăng ký hoặc đăng nhập được | |
| Người dùng (`USER`) | Mọi tài khoản đã đăng nhập | Realm role Keycloak |
| Trưởng nhóm (`OWNER`) | Người tạo nhóm hoặc được chuyển quyền; quản lý thành viên, chính sách giám sát mặc định | Vai trò trong team-service |
| Phó nhóm (`DEPUTY`) | Được trưởng nhóm gán; mời, xóa thư ký và thành viên, đổi cài đặt nhóm, quản lý công việc của nhóm (C17) | Vai trò trong team-service |
| Thư ký (`SECRETARY`) | Được trưởng nhóm gán; duyệt, giao, sửa, hủy mọi công việc của nhóm (C17) | Vai trò trong team-service |
| Thành viên nhóm (`MEMBER`) | Người thuộc nhóm, được mời họp, nhận việc | Vai trò trong team-service |
| Chủ trì (`HOST`) | Người điều hành một cuộc họp cụ thể | Vai trò trong meeting-service |
| Người tham gia (`PARTICIPANT`) | Người có mặt trong một cuộc họp cụ thể | Vai trò trong meeting-service |
| Người phụ trách (assignee) | Người được giao một công việc | Trường của task trong task-service |
| Quản trị viên (`ADMIN`) | Quản lý người dùng và cấu hình hệ thống | Realm role Keycloak |

Theo nguyên tắc P4 và P6 của COMMON-ARCHITECTURE, JWT chỉ mang hai role hệ thống (`USER`, `ADMIN`). Vai trò theo nhóm và theo cuộc họp do service sở hữu dữ liệu kiểm tra ở mỗi request, không nhét vào token.

### 2.2. Hệ thống ngoài

| Hệ thống | Dùng để | Ghi chú |
|---|---|---|
| Keycloak | Tài khoản, mật khẩu, phiên, role, token service-to-service | Theo mục 12 COMMON-ARCHITECTURE |
| Dịch vụ LLM | Tóm tắt, trích xuất công việc | Mỗi nhóm chọn API bên ngoài hoặc model chạy nội bộ (C04) |
| Engine STT | Phiên âm tiếng Việt | Tự host trong ai-service: faster-whisper với model PhoWhisper hoặc Whisper (C03), cỡ model chốt sau khi đo trên laptop của nhóm (C16) |
| SMTP (Mailpit khi dev) | Email lời mời, OTP, biên bản, nhắc hạn | |
| Object storage (MinIO) | Lưu file audio | Thêm mới so với stack chuẩn vì audio không nên nằm trong MySQL |
| LiveKit Cloud | Chuyển tiếng, hình, màn hình chia sẻ giữa các máy của cuộc họp trong MeetMate | Desktop nối thẳng bằng vé do meeting-service cấp. Chỉ nhận mã người dùng và mã cuộc họp (C18) |
| Ứng dụng họp (Meet, Zoom, Teams) | Nơi cuộc họp dùng link ngoài diễn ra | MeetMate không gọi API của chúng, chỉ chạy cạnh |
| Hệ điều hành | Mic, camera, cửa sổ đang mở, thời gian rảnh tay, thông báo hệ thống | Truy cập qua Electron |

---

## 3. Quy trình nghiệp vụ chính

### 3.1. Trước họp

1. Trưởng nhóm tạo nhóm, mời thành viên qua email hoặc mã mời.
2. Trưởng nhóm đặt chính sách giám sát mặc định của nhóm (bật hay tắt, dùng camera hay không, ngưỡng nhắc).
3. Chủ trì lên lịch cuộc họp: tiêu đề, thời gian, chương trình họp, người được mời, chế độ thu âm, chính sách giám sát cho buổi này.
4. Hệ thống gửi lời mời và nhắc trước giờ họp.

### 3.2. Trong họp

5. Người tham gia mở MeetMate, chọn cuộc họp, đọc và đồng ý điều khoản ghi âm và giám sát. Không đồng ý thì không tham gia được phiên ghi âm.
6. Chủ trì bấm bắt đầu. Cuộc họp chuyển sang `LIVE`.
7. Client của từng người gửi luồng audio lên ai-service. ai-service phiên âm và đẩy từng đoạn về cho mọi người tham gia.
8. Nếu cuộc họp bật giám sát, client theo dõi tín hiệu tập trung ngay trên máy. Tín hiệu vượt ngưỡng thì client nhắc riêng người đó. Kéo dài quá ngưỡng thứ hai thì client gửi cảnh báo lên focus-service. Trong lúc họp, chủ trì chỉ thấy số người đang mất tập trung, không thấy tên (C06).
9. Người tham gia có thể đánh dấu thời điểm quan trọng. Chủ trì có thể tạm dừng và tiếp tục ghi âm.
10. Chủ trì bấm kết thúc. Cuộc họp chuyển sang `ENDED`.

### 3.3. Sau họp

11. ai-service ghép bản phiên âm cuối, gọi LLM để tạo tóm tắt và danh sách công việc gợi ý.
12. meeting-service nhận tóm tắt và lưu thành bản nháp biên bản. task-service nhận danh sách việc và lưu ở trạng thái `SUGGESTED`.
13. Chủ trì xem, sửa biên bản, duyệt từng việc gợi ý (chấp nhận, sửa người phụ trách hoặc hạn, loại bỏ), rồi phát hành biên bản.
14. Người tham gia nhận thông báo biên bản và việc được giao. focus-service tạo báo cáo tập trung cho chủ trì; mỗi người xem được phần của mình và có thể giải trình.
15. Người phụ trách cập nhật tiến độ. Hệ thống nhắc khi gần đến hạn và khi quá hạn.

### 3.4. Sơ đồ tuần tự tổng quát

```mermaid
sequenceDiagram
    actor Host as Chủ trì
    actor P as Người tham gia
    participant App as MeetMate Desktop
    participant MS as meeting-service
    participant AI as ai-service
    participant FS as focus-service
    participant TS as task-service
    participant NS as notification-service

    Host->>MS: Lên lịch cuộc họp
    MS-->>NS: meeting.scheduled (Kafka)
    NS-->>P: Lời mời họp
    P->>MS: Đồng ý điều khoản, tham gia
    Host->>MS: Bắt đầu họp
    loop Trong họp
        App->>AI: Luồng audio (WebSocket)
        AI-->>NS: transcript.segment-finalized
        NS-->>App: Đoạn phiên âm (STOMP)
        App->>App: Theo dõi tập trung trên máy
        App->>FS: Cảnh báo khi vượt ngưỡng
        FS-->>NS: focus.live-status
        NS-->>Host: Số người đang mất tập trung
    end
    Host->>MS: Kết thúc họp
    MS-->>AI: meeting.ended
    AI->>AI: Ghép phiên âm, gọi LLM
    AI-->>MS: summary.generated
    AI-->>TS: actionitems.extracted
    Host->>TS: Duyệt công việc gợi ý
    Host->>MS: Phát hành biên bản
    MS-->>NS: minutes.published
    NS-->>P: Biên bản và việc được giao
```

---

## 4. Kiến trúc tổng thể

### 4.1. Sơ đồ

```mermaid
flowchart TB
    subgraph Client[Máy người dùng]
        DESK[MeetMate Desktop<br/>Electron + React]
        LOCAL[Bộ theo dõi tập trung<br/>chạy trên máy]
        DESK --- LOCAL
    end

    DESK -->|HTTPS /api/v1/**| GW[API Gateway<br/>Spring Cloud Gateway]
    DESK -->|WSS /ws/audio| GW
    DESK -->|WSS /ws/realtime STOMP| GW

    GW --> AUTH[auth-service]
    GW --> TEAM[team-service]
    GW --> MEET[meeting-service]
    GW --> TASK[task-service]
    GW --> FOCUS[focus-service]
    GW --> NOTI[notification-service<br/>hub realtime]
    GW --> AI[ai-service<br/>Python FastAPI]

    AUTH -->|password grant, admin API| IDP[(Keycloak + Postgres)]

    MEET -->|/internal| TEAM
    TASK -->|/internal| TEAM
    TASK -->|/internal| MEET
    FOCUS -->|/internal| MEET
    AI -->|/internal| MEET
    NOTI -->|/internal| MEET

    MEET -->|Outbox| BUS{{Kafka}}
    TEAM -->|Outbox| BUS
    TASK -->|Outbox| BUS
    FOCUS -->|Outbox| BUS
    AI -->|Outbox| BUS
    BUS --> NOTI
    BUS --> AI
    BUS --> MEET
    BUS --> TASK
    BUS --> FOCUS

    AI --> LLM[Dịch vụ LLM]
    AI --> S3[(MinIO<br/>file audio)]
    NOTI --> SMTP[SMTP / Mailpit]

    AUTH --- DB1[(MySQL auth)]
    TEAM --- DB2[(MySQL team)]
    MEET --- DB3[(MySQL meeting)]
    TASK --- DB4[(MySQL task)]
    FOCUS --- DB5[(MySQL focus)]
    NOTI --- DB6[(MySQL notification)]
    AI --- DB7[(MySQL ai)]
```

### 4.2. Vai trò từng thành phần

| Thành phần | Trách nhiệm | Không làm |
|---|---|---|
| MeetMate Desktop | Giao diện, thu audio, phát hiện tín hiệu tập trung trên máy, nhắc riêng, thông báo hệ điều hành, giữ phiên đăng nhập | Không tự quyết định quyền, không gửi ảnh camera hay tiêu đề cửa sổ lên server |
| API Gateway | CORS, xác minh JWT lần 1, route REST và WebSocket, sinh `X-Request-Id`, xóa header danh tính giả | Không chứa nghiệp vụ |
| auth-service | Facade Keycloak: đăng ký OTP, đăng nhập, refresh, đăng xuất, hồ sơ, quản lý người dùng cho admin | Không lưu mật khẩu, không tự ký token |
| team-service | Nhóm, thành viên, lời mời, vai trò trong nhóm, chính sách giám sát mặc định | Không biết gì về cuộc họp |
| meeting-service | Cuộc họp, người tham gia, đồng ý điều khoản, chương trình họp, đánh dấu, máy trạng thái cuộc họp, biên bản và phiên bản biên bản | Không phiên âm, không gọi LLM |
| ai-service | Nhận audio, VAD, STT, gán người nói, lưu phiên âm và file audio, chạy pipeline tóm tắt và trích xuất | Không quyết định biên bản cuối hay giao việc; kết quả chỉ là bản nháp |
| task-service | Công việc, người phụ trách, hạn, trạng thái, lịch sử, nhắc hạn | Không tự giao việc gợi ý khi chưa được duyệt |
| focus-service | Chính sách giám sát của từng cuộc họp, phiên giám sát, cảnh báo, giải trình, báo cáo tập trung | Không nhận ảnh, không nhận tên cửa sổ; không xử phạt |
| notification-service | Consumer Kafka → thông báo in-app, email; hub STOMP đẩy realtime (phiên âm, cảnh báo, thông báo) | Không là nguồn sự thật của dữ liệu nào ngoài thông báo |
| Keycloak | Người dùng, mật khẩu, phiên, realm role, client cho từng service | |
| Kafka | Event bus, DLQ | Không dùng cho bước cần trả lời ngay |

### 4.3. Nguyên tắc áp dụng

MeetMate giữ nguyên P1 đến P13 của COMMON-ARCHITECTURE (database per service, một điểm vào, identity tách riêng, không tin client, deny by default, outbox, idempotency, hợp đồng trước code, migration Flyway, lỗi có mã ổn định, không lộ dữ liệu nhạy cảm). Bảng dưới ghi cách hiểu cụ thể với MeetMate và hai nguyên tắc thêm vào.

| # | Nguyên tắc | Áp dụng trong MeetMate |
|---|---|---|
| P4 | Không tin client | `userId` lấy từ JWT. Người nói của một đoạn phiên âm lấy từ người sở hữu luồng audio đã xác thực, không lấy từ field client gửi |
| P7 | REST khi cần trả lời ngay | Kiểm tra thành viên nhóm, kiểm tra người tham gia, mở phiên giám sát dùng REST nội bộ. Tóm tắt, trích xuất, thông báo dùng Kafka |
| P9 | Thao tác lặp lại an toàn | Consumer dedup theo `messageId`. ai-service xử lý `meeting.ended` theo `meetingId` nên nhận lặp không tạo hai bản tóm tắt. Client gửi cảnh báo kèm `clientEventId` |
| P13 | Không lộ dữ liệu nhạy cảm | Không log nội dung phiên âm, audio, prompt LLM có nội dung họp. Không lưu ảnh camera ở đâu cả |
| P14 | Xử lý giám sát trên máy | Camera và danh sách cửa sổ chỉ được đọc trên máy người dùng. Server chỉ nhận loại tín hiệu, thời điểm, thời lượng, độ tin cậy |
| P15 | Đồng ý trước, minh bạch sau | Người tham gia phải đồng ý điều khoản ghi âm và giám sát của từng cuộc họp. Mỗi người xem được toàn bộ dữ liệu giám sát của chính mình và giải trình được |

### 4.4. Tech stack

Phần backend Java, Keycloak, Kafka, MySQL, Docker giữ đúng mục 4 COMMON-ARCHITECTURE. Bảng dưới chỉ ghi phần thêm hoặc đổi.

| Tầng | Công nghệ | Lý do |
|---|---|---|
| Desktop shell | Electron, electron-vite, electron-builder | Cần truy cập mic, audio hệ thống, camera, cửa sổ đang mở, khay hệ thống; dùng lại được React và TypeScript của nhóm |
| Renderer | React 19, TypeScript strict, Vite, React Router | Thay Next.js vì ứng dụng desktop không cần server rendering (C10). Giữ Tailwind CSS 4, shadcn/ui, TanStack Query 5, React Hook Form + Zod, sonner |
| Theo dõi cửa sổ | Thư viện đọc cửa sổ đang active (`get-windows`), `powerMonitor` của Electron | Lấy tiến trình foreground và thời gian rảnh tay |
| Thị giác trên máy | MediaPipe Tasks Vision (Face Landmarker) chạy trong Web Worker | Phát hiện có mặt, hướng đầu, không gửi ảnh ra ngoài |
| Service AI | Python, FastAPI, Uvicorn, PyJWT, PyMySQL | Theo mục 18 COMMON-ARCHITECTURE |
| STT | faster-whisper (CTranslate2), model PhoWhisper hoặc Whisper cỡ vừa với 4 GB VRAM (C16), Silero VAD | Hỗ trợ tiếng Việt, chạy được trên GPU hoặc CPU |
| Tách người nói | pyannote.audio | Chỉ dùng cho chế độ `HOST_LOOPBACK`, `ROOM` và `IMPORT` |
| LLM | Lớp `LlmProvider` có hai bản cài: gọi API bên ngoài, gọi model nội bộ | Mỗi nhóm chọn một bản cài; đổi nhà cung cấp không sửa pipeline (C04) |
| Kafka cho Python | aiokafka | Consumer và producer bất đồng bộ trong FastAPI |
| Lưu file | MinIO (S3 API) | Audio dung lượng lớn, cần xóa theo hạn lưu trữ |
| Xuất biên bản | Sinh Markdown, DOCX, PDF ở meeting-service | Chi tiết thư viện chốt ở đặc tả |

### 4.5. Cổng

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

---

## 5. Ứng dụng desktop

### 5.1. Tiến trình trong Electron

```mermaid
flowchart LR
    subgraph Main[Main process - Node.js]
        TOK[Token store<br/>safeStorage]
        WIN[Theo dõi cửa sổ<br/>và thời gian rảnh tay]
        TRAY[Khay hệ thống,<br/>thông báo OS]
        UPD[Auto update]
    end
    subgraph Preload[Preload]
        BRIDGE[contextBridge API<br/>có kiểu, whitelist]
    end
    subgraph Renderer[Renderer - React]
        UI[Màn hình]
        API[lib/api/client.ts]
        AUD[AudioWorklet<br/>thu và nén audio]
        ENG[Focus engine<br/>bộ đếm, nhắc riêng]
        VIS[Web Worker<br/>MediaPipe]
    end
    UI --> API
    UI --> AUD
    UI --> ENG
    ENG --> VIS
    Renderer <-->|IPC| BRIDGE
    BRIDGE <--> Main
```

Quy tắc bảo mật Electron: `contextIsolation: true`, `nodeIntegration: false`, `sandbox: true`, có Content Security Policy, renderer chỉ gọi được các hàm preload công bố. Renderer không đọc file hệ thống và không giữ refresh token. Kênh IPC, CSP, thu âm, deep link, đóng gói ở [desktop.md](docs/architecture/desktop.md).

### 5.2. Thu âm

| Chế độ | Cách làm | Người nói | Dùng khi |
|---|---|---|---|
| `PER_DEVICE` (mặc định) | Mỗi client gửi luồng mic của chính mình | Lấy từ tài khoản sở hữu luồng | Họp online, mỗi người một máy |
| `HOST_LOOPBACK` | Máy chủ trì gửi mic của mình cộng âm thanh hệ thống (loopback qua `desktopCapturer`) | pyannote tách người nói, chủ trì gán tên | Họp online có người không cài MeetMate |
| `ROOM` | Một máy thu mic chung của phòng | pyannote tách người nói, chủ trì gán tên | Họp trực tiếp |
| `IMPORT` | Chủ trì tải file ghi âm lên sau họp | pyannote tách người nói | Cuộc họp đã ghi âm bằng công cụ khác |

Audio được thu ở 16 kHz mono, bật `echoCancellation` và `noiseSuppression` của `getUserMedia`. Client gửi khung audio nhị phân qua WebSocket; ai-service dùng VAD cắt đoạn có tiếng nói trước khi phiên âm. Ở chế độ `PER_DEVICE`, loa của người này có thể lọt vào mic người kia và tạo đoạn trùng. Ứng dụng khuyên dùng tai nghe. ai-service bỏ đoạn có nội dung trùng trong cùng khoảng thời gian (C02).

Chủ trì chọn chế độ khi lên lịch cuộc họp. STT tự host trong ai-service, audio không gửi tới bên thứ ba để phiên âm (C03).

### 5.3. Theo dõi tập trung trên máy

| Mã | Tín hiệu | Cách phát hiện | Cần camera | Gửi lên server |
|---|---|---|---|---|
| S1 | Dùng ứng dụng ngoài cuộc họp | Tiến trình hoặc tên miền foreground thuộc danh mục bị hạn chế (mạng xã hội, video, game) | Không | Danh mục (`SOCIAL`, `VIDEO`, `GAME`, `OTHER`), không gửi tên cửa sổ |
| S2 | Rời khỏi máy | Không thấy khuôn mặt trong khung hình quá ngưỡng | Có | Loại và thời lượng |
| S3 | Không nhìn màn hình | Hướng đầu lệch quá góc ngưỡng trong thời gian dài | Có | Loại và thời lượng |
| S4 | Không tương tác | Không có thao tác chuột, phím và không nói trong thời gian dài | Không | Loại và thời lượng, trọng số thấp vì người nghe cũng ít thao tác |
| S5 | Dùng điện thoại | Nhận diện điện thoại trong khung hình | Có | Để giai đoạn sau |

Theo C05, S1 và S4 bật mặc định. S2 và S3 chỉ chạy khi chủ trì bật camera cho cuộc họp đó (`cameraEnabled`, mặc định tắt); cuộc họp tắt camera thì desktop không mở camera và không nạp MediaPipe. S5 để giai đoạn sau.

Focus engine đếm thời gian riêng cho từng tín hiệu, không gộp thành một điểm trong lúc họp. Mỗi tín hiệu có hai ngưỡng do chính sách cuộc họp quy định (V14):

1. Vượt ngưỡng nhắc: client hiện thông báo riêng cho người đó. Server không biết.
2. Vượt ngưỡng cảnh báo (tín hiệu kéo dài thêm): client gửi cảnh báo lên focus-service và cập nhật khi tín hiệu kết thúc. Trong lúc họp, chủ trì chỉ thấy số người đang có cảnh báo mở. Tên và chi tiết từng người chỉ có trong báo cáo sau họp (C06).

Ứng dụng họp (Meet, Zoom, Teams) và tài liệu của cuộc họp luôn được coi là hợp lệ. Admin quản lý danh mục mặc định; trưởng nhóm thêm ngoại lệ cho nhóm. Tín hiệu, bộ đếm, danh mục seed và công thức tỉ lệ tập trung trong báo cáo ở [focus-engine.md](docs/architecture/focus-engine.md).

### 5.4. Phiên đăng nhập trên desktop

COMMON-ARCHITECTURE lưu refresh token trong cookie HttpOnly của trình duyệt. Electron tải giao diện từ file cục bộ nên cookie `SameSite=Strict` với Gateway không dùng được như bản web. Theo C08, auth-service có nhóm endpoint riêng cho desktop (đăng nhập, refresh, đăng xuất), trả và nhận refresh token trong body. Main process mã hóa token bằng `safeStorage` (DPAPI trên Windows) và tự làm mới. Renderer chỉ nhận access token trong bộ nhớ qua IPC.

### 5.5. Cấu trúc thư mục

```text
desktop-app/
├── AGENTS.md                    # quy tắc cho người và AI viết code desktop
├── electron.vite.config.ts
├── electron-builder.yml
├── (biến VITE_*)                # đọc từ .env ở gốc repo, mẫu trong .env.sample
└── src/
    ├── main/                    # Node.js, quyền hệ điều hành
    │   ├── index.ts             # tạo cửa sổ, cấu hình bảo mật
    │   ├── ipc/                 # handler IPC, kiểm tham số
    │   ├── auth/token-store.ts  # safeStorage
    │   ├── monitor/             # cửa sổ foreground, idle, phân loại ứng dụng
    │   ├── tray.ts, notifications.ts, updater.ts
    ├── preload/index.ts         # contextBridge, kiểu khai báo trong shared/
    ├── shared/                  # kiểu IPC dùng chung main và renderer
    └── renderer/
        ├── app/                 # route: auth, teams, meetings, live, minutes, tasks, focus, settings, admin
        ├── components/ui/       # shadcn/ui
        ├── components/features/ # meeting/, transcript/, minutes/, task/, focus/, team/
        ├── hooks/use-api.ts
        ├── lib/api/             # client.ts, endpoints.ts, adapters.ts, errors.ts
        ├── lib/realtime/        # STOMP client, audio socket
        ├── lib/focus/           # focus engine, ngưỡng, bộ đếm
        ├── workers/             # focus-vision.worker.ts (MediaPipe)
        ├── audio/               # AudioWorklet
        ├── schemas/forms.ts
        └── types/
```

Các quy tắc UI ở mục 17.5 COMMON-ARCHITECTURE giữ nguyên: không hardcode URL, nút ghi chống bấm đúp, màn hình có đủ trạng thái skeleton, rỗng, lỗi, có dữ liệu, hành động nguy hiểm có modal xác nhận, ẩn menu theo vai trò chỉ để UX.

---

## 6. Danh mục service

### 6.1. Bảng tổng hợp

| Service | Ngôn ngữ | Sở hữu dữ liệu | Gọi REST nội bộ tới | Phát topic | Nhận topic |
|---|---|---|---|---|---|
| api-gateway | Java WebFlux | Không | | | |
| auth-service | Java | Hồ sơ người dùng | Keycloak | `user.registered` | |
| team-service | Java | Nhóm, thành viên, lời mời, chính sách nhóm | auth (tra hồ sơ) | `team.member-invited`, `team.member-joined`, `team.member-removed` | |
| meeting-service | Java | Cuộc họp, người tham gia, đồng ý, chương trình, đánh dấu, biên bản | team | `meeting.scheduled`, `meeting.updated`, `meeting.cancelled`, `meeting.started`, `meeting.paused`, `meeting.resumed`, `meeting.ended`, `participant.joined`, `participant.left`, `participant.media-changed`, `minutes.published` | `processing.progressed`, `summary.generated`, `processing.failed`, `team.member-removed` |
| task-service | Java | Công việc, nguồn gốc, lịch sử | team, meeting | `tasks.suggested`, `tasks.unassigned`, `task.assigned`, `task.status-changed`, `task.due-soon`, `task.overdue` | `actionitems.extracted`, `team.member-removed` |
| focus-service | Java | Chính sách giám sát cuộc họp, phiên giám sát, cảnh báo, giải trình, báo cáo | meeting, team | `focus.live-status`, `focus.report-ready`, `focus.warning-disputed`, `focus.dispute-resolved` | `meeting.started`, `participant.left`, `meeting.ended` |
| notification-service | Java | Thông báo, tùy chọn thông báo, template email | meeting (kiểm quyền subscribe) | | gần như mọi topic ở trên |
| ai-service | Python | Luồng audio, file audio, đoạn phiên âm, job xử lý, kết quả AI thô | meeting, task | `transcript.segment-finalized`, `processing.progressed`, `summary.generated`, `actionitems.extracted`, `processing.failed` | `meeting.started`, `meeting.paused`, `meeting.resumed`, `participant.left`, `meeting.ended` |

### 6.2. Ghi chú từng service

auth-service làm đúng mục 12.2 COMMON-ARCHITECTURE, thêm endpoint đăng nhập cho client desktop theo C08. Hồ sơ lưu họ tên, avatar, tên hiển thị dùng khi AI gán người nói.

team-service giữ vai trò `OWNER`, `DEPUTY`, `SECRETARY` và `MEMBER` (C17). Nhóm có đúng một `OWNER` tại một thời điểm. `team_settings` lưu chế độ LLM của nhóm (C04) và thời gian lưu phiên âm, biên bản (C07). API nội bộ `GET /internal/teams/{teamId}/members/{userId}` trả vai trò, dùng cho meeting-service và task-service kiểm quyền.

meeting-service sở hữu máy trạng thái cuộc họp và biên bản. Mọi thành viên nhóm tạo được cuộc họp, người tạo là chủ trì (C11). Lúc tạo, service chụp chế độ LLM của nhóm vào cuộc họp và gửi kèm trong `meeting.ended` (C04). Khi nhận `summary.generated`, service lưu nội dung thành phiên bản biên bản ở trạng thái `DRAFT`. Chủ trì sửa tạo phiên bản mới, phát hành chuyển biên bản sang `PUBLISHED`.

ai-service chạy hai việc tách nhau. Việc realtime: nhận audio qua `/ws/audio`, VAD, STT, phát từng đoạn đã chốt. Việc sau họp: khi nhận `meeting.ended`, tạo job theo `meetingId`, ghép phiên âm, gọi LLM theo prompt cố định, kiểm kết quả theo JSON schema, ghi kết quả và outbox trong cùng transaction. Kết quả trích xuất công việc phải có trích đoạn và id đoạn phiên âm làm bằng chứng; mục không có bằng chứng bị loại.

task-service tạo công việc `SUGGESTED` từ `actionitems.extracted`. Người phụ trách AI đoán ra chỉ là gợi ý: service kiểm người đó thuộc nhóm qua team-service, không khớp thì để trống. Hạn viết tương đối ("thứ Sáu tuần sau") được ai-service quy về ngày tuyệt đối theo ngày họp và múi giờ của nhóm.

focus-service chụp lại chính sách giám sát lúc cuộc họp bắt đầu, nên sửa chính sách nhóm sau đó không đổi luật của buổi đang họp. Service nhận cảnh báo từ client, kiểm người gửi đang là người tham gia của cuộc họp `LIVE` và đã đồng ý điều khoản. Mỗi lần số người có cảnh báo mở thay đổi, service phát `focus.live-status` chỉ gồm hai con số: số người đang mất tập trung và số người đang giám sát (C06). Khi cuộc họp kết thúc, service tổng hợp báo cáo theo từng người. Dữ liệu giám sát bị xóa khi hết hạn giải trình (C07).

notification-service là hub realtime duy nhất. Client mở một kết nối STOMP tới `/ws/realtime`; service đẩy phiên âm, cảnh báo, thông báo theo destination và kiểm quyền ở lệnh `SUBSCRIBE`.

---

## 7. Giao tiếp giữa các thành phần

### 7.1. Route ở Gateway

| Tiền tố công khai | Service đích |
|---|---|
| `/api/v1/auth/**`, `/api/v1/me/**`, `/api/v1/admin/users/**` | auth-service |
| `/api/v1/teams/**`, `/api/v1/team-invitations/**`, `/api/v1/admin/teams/**` | team-service |
| `/api/v1/meetings/**` (gồm biên bản `/meetings/{id}/minutes/**`), `/api/v1/admin/meetings/**` | meeting-service |
| `/api/v1/transcripts/**`, `/api/v1/recordings/**`, `/api/v1/ai/**`, `/api/v1/admin/ai/**` | ai-service |
| `/api/v1/tasks/**`, `/api/v1/admin/tasks/**` | task-service |
| `/api/v1/focus/**`, `/api/v1/admin/focus/**` | focus-service |
| `/api/v1/notifications/**` | notification-service |
| `/ws/audio` | ai-service (WebSocket nhị phân) |
| `/ws/realtime` | notification-service (STOMP) |
| `/internal/**` | Không route, `denyAll` |

Bảng route đầy đủ và mục lục endpoint ở [docs/api/README.md](docs/api/README.md).

### 7.2. REST nội bộ chính

| Bên gọi | Bên nhận | Mục đích |
|---|---|---|
| meeting | team | Kiểm người tạo cuộc họp là thành viên, lấy danh sách thành viên để mời |
| task | team | Kiểm người phụ trách thuộc nhóm |
| task | meeting | Kiểm chủ trì khi duyệt công việc gợi ý |
| focus | meeting | Kiểm người tham gia, trạng thái cuộc họp, đã đồng ý điều khoản |
| ai | task | Lấy tiêu đề và trạng thái của việc đã xử lý để loại gợi ý trùng khi trích xuất lại (UC-SUM-04 A1) |
| ai | meeting | Kiểm người mở luồng audio là người tham gia của cuộc họp `LIVE`; lấy danh sách tên người tham gia cho prompt |
| notification | meeting | Kiểm quyền nghe destination của một cuộc họp |
| meeting | ai | Yêu cầu tạo lại tóm tắt (`POST /internal/meetings/{id}/reprocess`), kiểm file ghi âm nhập |

Endpoint cụ thể của từng dòng, cùng các lời gọi phát sinh khi viết OpenAPI, ở mục "REST nội bộ" của [docs/api/README.md](docs/api/README.md).

Mọi lời gọi theo mục 7.3 và 12.4 COMMON-ARCHITECTURE: token `client_credentials`, timeout rõ ràng, lỗi tạm thời trả `<TARGET>_SERVICE_UNAVAILABLE`.

### 7.3. Kafka topic

| Topic | Producer | Consumer | Key |
|---|---|---|---|
| `user.registered` | auth | notification | `userId` |
| `team.member-invited` | team | notification | `teamId` |
| `team.member-joined` | team | notification | `teamId` |
| `team.member-removed` | team | task, meeting, notification | `teamId` |
| `meeting.scheduled` | meeting | notification | `meetingId` |
| `meeting.updated` | meeting | notification | `meetingId` |
| `meeting.cancelled` | meeting | notification | `meetingId` |
| `meeting.started` | meeting | ai, focus, notification | `meetingId` |
| `meeting.paused`, `meeting.resumed` | meeting | ai, notification | `meetingId` |
| `meeting.ended` | meeting | ai, focus, notification | `meetingId` |
| `participant.joined` | meeting | notification | `meetingId` |
| `participant.left` | meeting | ai, focus, notification | `meetingId` |
| `participant.media-changed` | meeting | notification | `meetingId` |
| `transcript.segment-finalized` | ai | notification | `meetingId` |
| `summary.generated` | ai | meeting, notification | `meetingId` |
| `actionitems.extracted` | ai | task | `meetingId` |
| `processing.progressed` | ai | meeting, notification | `meetingId` |
| `processing.failed` | ai | meeting, notification | `meetingId` |
| `minutes.published` | meeting | notification | `meetingId` |
| `tasks.suggested` | task | notification | `meetingId` |
| `tasks.unassigned` | task | notification | `teamId` |
| `task.assigned`, `task.status-changed` | task | notification | `taskId` |
| `task.due-soon`, `task.overdue` | task (scheduler) | notification | `taskId` |
| `focus.live-status` | focus | notification | `meetingId` |
| `focus.report-ready` | focus | notification | `meetingId` |
| `focus.warning-disputed` | focus | notification | `warningId` |
| `focus.dispute-resolved` | focus | notification | `warningId` |

Payload, điều kiện phát và ví dụ JSON của từng topic ở [docs/kafka/events.md](docs/kafka/events.md).

Envelope, outbox, DLQ, dedup theo mục 15 COMMON-ARCHITECTURE. `transcript.segment-finalized` có lưu lượng cao nhất (một message cho mỗi đoạn phiên âm); payload chỉ mang id đoạn, người nói, mốc thời gian và văn bản.

### 7.4. Kênh realtime

| Kênh | Hướng | Nội dung | Ai được nghe |
|---|---|---|---|
| `/ws/audio?meetingId=` | Client → ai-service | Khung audio nhị phân; ai-service trả bản phiên âm tạm (partial) về đúng người gửi | Người tham gia đã xác thực |
| `/topic/meetings/{id}/transcript` | Server → client | Đoạn phiên âm đã chốt | Người tham gia của cuộc họp |
| `/topic/meetings/{id}/state` | Server → client | Bắt đầu, tạm dừng, kết thúc, người vào ra | Người tham gia |
| `/topic/meetings/{id}/focus` | Server → client | Số người đang mất tập trung và số người đang giám sát, không có tên (C06) | Chủ trì |
| `/user/queue/notifications` | Server → client | Thông báo cá nhân | Chính người đó |

JWT của `/ws/audio` gửi trong frame đầu tiên sau khi mở kết nối; JWT của STOMP gửi trong frame `CONNECT` (mục 16 COMMON-ARCHITECTURE).

---

## 8. Các luồng xử lý chính

### 8.1. Phiên âm trực tiếp

```mermaid
sequenceDiagram
    participant C as Desktop (người nói)
    participant GW as Gateway
    participant AI as ai-service
    participant MS as meeting-service
    participant K as Kafka
    participant NS as notification-service
    participant O as Desktop (người khác)

    C->>GW: Mở /ws/audio?meetingId=...
    GW->>AI: Chuyển kết nối
    C->>AI: Frame xác thực (JWT)
    AI->>MS: /internal kiểm người tham gia, cuộc họp LIVE
    MS-->>AI: Hợp lệ
    loop Mỗi khung audio
        C->>AI: Audio 16 kHz
        AI->>AI: VAD, STT
        AI-->>C: Bản tạm (partial)
    end
    AI->>AI: Chốt đoạn, ghi segment + outbox
    AI->>K: transcript.segment-finalized
    K->>NS: Nhận
    NS-->>O: /topic/meetings/{id}/transcript
    NS-->>C: /topic/meetings/{id}/transcript
```

Khi mất mạng, client giữ audio trong bộ đệm có giới hạn và gửi lại khi nối lại; mỗi khung có số thứ tự để ai-service bỏ khung trùng.

### 8.2. Tóm tắt và trích xuất sau họp

```mermaid
sequenceDiagram
    actor H as Chủ trì
    participant MS as meeting-service
    participant AI as ai-service
    participant LLM as Dịch vụ LLM
    participant TS as task-service
    participant NS as notification-service

    H->>MS: POST /meetings/{id}/end
    MS->>MS: LIVE → ENDED, ghi outbox
    MS-->>AI: meeting.ended
    AI->>AI: Tạo job theo meetingId (bỏ qua nếu đã có)
    AI->>AI: Ghép và làm sạch phiên âm
    AI->>LLM: Prompt tóm tắt
    AI->>LLM: Prompt trích xuất công việc
    AI->>AI: Kiểm JSON schema, kiểm bằng chứng
    AI-->>MS: summary.generated
    AI-->>TS: actionitems.extracted
    MS->>MS: Lưu biên bản DRAFT
    TS->>TS: Tạo task SUGGESTED
    MS-->>NS: (qua summary.generated)
    NS-->>H: "Biên bản nháp đã sẵn sàng"
    H->>TS: Duyệt từng việc
    H->>MS: POST /minutes/{id}/publish
    MS-->>NS: minutes.published
```

Cuộc họp dài được chia thành nhiều phần theo giới hạn ngữ cảnh của model: tóm tắt từng phần trước, gộp sau. LLM lỗi tạm thời thì job retry có backoff; hết lượt thì ai-service phát `processing.failed`, chủ trì bấm tạo lại được.

### 8.3. Cảnh báo làm việc riêng

```mermaid
sequenceDiagram
    participant ENG as Focus engine (trên máy)
    participant U as Người tham gia
    participant FS as focus-service
    participant MS as meeting-service
    participant NS as notification-service
    actor H as Chủ trì

    ENG->>FS: POST /focus/sessions (bắt đầu phiên giám sát)
    FS->>MS: /internal kiểm người tham gia, đồng ý
    FS-->>ENG: Chính sách cuộc họp (ngưỡng, tín hiệu được bật)
    loop Trong họp
        ENG->>ENG: Đọc tín hiệu, tính điểm
        alt Vượt ngưỡng nhắc
            ENG-->>U: Thông báo riêng trên máy
        end
        alt Vượt ngưỡng cảnh báo
            ENG->>FS: POST /focus/warnings (clientEventId)
            FS->>FS: Lưu cảnh báo RAISED, tính lại số người, outbox
            FS-->>NS: focus.live-status (chỉ số lượng)
            NS-->>H: /topic/meetings/{id}/focus
        end
        alt Tín hiệu kết thúc
            ENG->>FS: PATCH /focus/warnings/{id} (thời điểm kết thúc)
            FS-->>NS: focus.live-status
        end
    end
    FS->>FS: meeting.ended → tổng hợp báo cáo
    FS-->>NS: focus.report-ready
```

---

## 9. Máy trạng thái

### 9.1. Cuộc họp

```mermaid
stateDiagram-v2
    [*] --> SCHEDULED: Lên lịch
    SCHEDULED --> LIVE: Chủ trì bắt đầu
    SCHEDULED --> CANCELLED: Chủ trì hủy
    LIVE --> PAUSED: Tạm dừng ghi âm
    PAUSED --> LIVE: Tiếp tục
    LIVE --> ENDED: Chủ trì kết thúc
    PAUSED --> ENDED: Chủ trì kết thúc
    LIVE --> ENDED: Hết thời lượng tối đa (scheduler)
    ENDED --> [*]
    CANCELLED --> [*]
```

Cuộc họp chế độ `IMPORT` được tạo thẳng ở `ENDED` sau khi file tải lên xong.

### 9.2. Xử lý AI (job trong ai-service)

```mermaid
stateDiagram-v2
    [*] --> PENDING: Nhận meeting.ended
    PENDING --> TRANSCRIBING: Còn audio chưa phiên âm
    PENDING --> SUMMARIZING: Phiên âm đã đủ
    TRANSCRIBING --> SUMMARIZING
    SUMMARIZING --> EXTRACTING
    EXTRACTING --> COMPLETED
    TRANSCRIBING --> FAILED
    SUMMARIZING --> FAILED
    EXTRACTING --> FAILED
    FAILED --> PENDING: Chủ trì yêu cầu tạo lại
    COMPLETED --> PENDING: Chủ trì yêu cầu tạo lại
```

### 9.3. Biên bản

```mermaid
stateDiagram-v2
    [*] --> DRAFT: Nhận summary.generated
    DRAFT --> DRAFT: Chủ trì sửa (tạo phiên bản mới)
    DRAFT --> PUBLISHED: Chủ trì phát hành
    PUBLISHED --> DRAFT: Chủ trì mở lại để sửa
```

Tạo lại tóm tắt khi biên bản đã `PUBLISHED` chỉ thêm một phiên bản nháp mới; bản đã phát hành giữ nguyên cho tới khi chủ trì phát hành lại.

### 9.4. Công việc

```mermaid
stateDiagram-v2
    [*] --> SUGGESTED: AI trích xuất
    [*] --> OPEN: Tạo thủ công
    SUGGESTED --> OPEN: Chủ trì chấp nhận
    SUGGESTED --> REJECTED: Chủ trì loại bỏ
    OPEN --> IN_PROGRESS: Người phụ trách bắt đầu
    IN_PROGRESS --> DONE: Hoàn thành
    DONE --> IN_PROGRESS: Mở lại
    OPEN --> CANCELLED
    IN_PROGRESS --> CANCELLED
```

"Quá hạn" không phải trạng thái lưu trong DB; giao diện suy ra từ `dueAt < now` và trạng thái chưa `DONE`.

### 9.5. Cảnh báo tập trung

```mermaid
stateDiagram-v2
    [*] --> RAISED: Client gửi cảnh báo
    RAISED --> ACKNOWLEDGED: Người tham gia xác nhận
    RAISED --> DISPUTED: Người tham gia giải trình
    ACKNOWLEDGED --> DISPUTED: Người tham gia giải trình
    DISPUTED --> UPHELD: Chủ trì giữ cảnh báo
    DISPUTED --> DISMISSED: Chủ trì bỏ cảnh báo
```

Cảnh báo `DISMISSED` không tính vào báo cáo tập trung.

---

## 10. Mô hình dữ liệu mức khái niệm

Mỗi service một database (P1). Cột tham chiếu sang service khác chỉ là UUID mềm, không có khóa ngoại vật lý. Bảng `outbox_events` (service phát Kafka) và `processed_events` (service nhận Kafka) không lặp lại trong bảng dưới.

| Service | Bảng chính | Trường đáng chú ý |
|---|---|---|
| auth | `user_profiles`, `otp_challenges`, `admin_audit_logs` | `user_profiles.id` bằng `sub` Keycloak, `display_name`, `avatar_object_key`; `otp_challenges.otp_hash`, `failed_attempts` |
| team | `teams`, `team_members`, `team_invitations`, `team_invite_codes`, `team_settings`, `team_focus_policies`, `team_app_exceptions` | `team_members.role` (`OWNER`, `DEPUTY`, `SECRETARY`, `MEMBER`), `team_invite_codes.code`, `expires_at`, `team_settings.llm_mode` |
| meeting | `meetings`, `agenda_items`, `meeting_participants`, `meeting_consents`, `meeting_pauses`, `meeting_bookmarks`, `minutes`, `minutes_versions` | `meetings.team_id`, `host_id`, `status`, `capture_mode`, `focus_enabled`, `camera_enabled`, `llm_mode`, `terms_version`; `minutes_versions.content` (JSON có cấu trúc), `source` (`AI`, `HOST`) |
| ai | `meeting_contexts`, `audio_streams`, `audio_chunks`, `recordings`, `recording_upload_parts`, `speaker_labels`, `transcript_segments`, `transcript_segment_edits`, `processing_jobs`, `ai_results`, `prompt_templates`, `qa_usage`, `ai_settings` | `transcript_segments.speaker_user_id`, `start_ms`, `end_ms`, `text` (FULLTEXT ngram), `confidence`, `status` (`FINAL`, `DUPLICATE`); `audio_chunks.object_key` (MinIO) |
| task | `tasks`, `task_sources`, `task_history` | `tasks.team_id`, `meeting_id`, `assignee_id`, `due_at`, `status`; `task_sources.segment_ids`, `quote`, `confidence` |
| focus | `focus_settings`, `app_catalog_items`, `meeting_focus_policies`, `focus_sessions`, `focus_self_pauses`, `focus_warnings`, `warning_disputes`, `focus_reports`, `focus_participant_reports` | `focus_warnings.signal_type`, `app_category`, `started_at`, `duration_sec`, `confidence`, `client_event_id` (UNIQUE theo session) |
| notification | `user_directory`, `notifications`, `notification_preferences`, `email_deliveries`, `meeting_reminders` | `notifications.user_id`, `type`, `read_at`, `expires_at` |

Nội dung biên bản lưu dạng JSON có cấu trúc để dựng lại được giao diện và xuất file:

```json
{
  "overview": "Nhóm rà soát tiến độ sprint 3 và chốt phạm vi demo.",
  "topics": [{ "title": "Tiến độ backend", "points": ["..."], "segmentIds": ["..."] }],
  "decisions": [{ "text": "Demo dùng dữ liệu mẫu, không dùng dữ liệu thật", "segmentIds": ["..."] }],
  "openIssues": [{ "text": "Chưa chọn thư viện xuất PDF", "owner": null }],
  "actionItemIds": ["..."]
}
```

Chi tiết cột, kiểu, index, ràng buộc và thời gian lưu nằm trong [docs/database/](docs/database/README.md). Mẫu email là file template trong service, nên không có bảng `email_templates`.

---

## 11. Use case

### 11.1. Sơ đồ tổng quát

```mermaid
flowchart LR
    Guest([Khách])
    User([Người dùng])
    Owner([Trưởng nhóm])
    Host([Chủ trì])
    Part([Người tham gia])
    Assignee([Người phụ trách])
    Admin([Quản trị viên])
    Sys([Hệ thống AI / Scheduler])

    subgraph AUTH[Tài khoản]
        A1(Đăng ký, đăng nhập, đăng xuất)
        A2(Quên mật khẩu, hồ sơ)
    end
    subgraph TEAM[Nhóm]
        T1(Tạo nhóm, mời, tham gia)
        T2(Quản lý thành viên, chính sách nhóm)
    end
    subgraph MEET[Cuộc họp]
        M1(Lên lịch, sửa, hủy)
        M2(Đồng ý điều khoản, tham gia)
        M3(Bắt đầu, tạm dừng, kết thúc)
        M4(Nhập file ghi âm)
    end
    subgraph TRANS[Phiên âm]
        R1(Phiên âm trực tiếp)
        R2(Xem lại, tìm kiếm, sửa phiên âm)
    end
    subgraph SUM[Biên bản]
        S1(Tạo tóm tắt tự động)
        S2(Sửa, tạo lại, phát hành, xuất biên bản)
    end
    subgraph TASK[Công việc]
        K1(Trích xuất công việc)
        K2(Duyệt việc gợi ý, giao việc)
        K3(Cập nhật trạng thái, xem việc)
        K4(Nhắc hạn)
    end
    subgraph FOCUS[Tập trung]
        F1(Cấu hình giám sát cuộc họp)
        F2(Theo dõi và nhắc riêng)
        F3(Cảnh báo, báo cáo)
        F4(Giải trình, xử lý giải trình)
    end
    subgraph ADM[Quản trị]
        D1(Quản lý người dùng, cấu hình hệ thống)
    end

    Guest --> A1
    User --> A1 & A2 & T1 & K3
    Owner --> T2 & M1
    Host --> M1 & M3 & M4 & R2 & S2 & K2 & F1 & F3 & F4
    Part --> M2 & R1 & R2 & F2 & F4
    Assignee --> K3
    Admin --> D1
    Sys --> R1 & S1 & K1 & K4 & F2
```

Quan hệ kế thừa: Trưởng nhóm, Chủ trì, Người tham gia, Người phụ trách đều là Người dùng. Một người có thể vừa là trưởng nhóm vừa là chủ trì trong cùng cuộc họp.

### 11.2. Danh sách use case

Ưu tiên theo MoSCoW: M (bắt buộc cho bản demo), S (nên có), C (có thì tốt).

#### Tài khoản

| Mã | Tên | Actor chính | Service | Ưu tiên |
|---|---|---|---|---|
| UC-AUTH-01 | Đăng ký tài khoản bằng email và OTP | Khách | auth | M |
| UC-AUTH-02 | Đăng nhập | Khách | auth | M |
| UC-AUTH-03 | Đăng xuất | Người dùng | auth | M |
| UC-AUTH-04 | Quên và đặt lại mật khẩu | Khách | auth (Keycloak) | S |
| UC-AUTH-05 | Xem và cập nhật hồ sơ | Người dùng | auth | M |

#### Nhóm

| Mã | Tên | Actor chính | Service | Ưu tiên |
|---|---|---|---|---|
| UC-TEAM-01 | Tạo nhóm | Người dùng | team | M |
| UC-TEAM-02 | Mời thành viên qua email hoặc mã mời | Trưởng nhóm | team | M |
| UC-TEAM-03 | Tham gia nhóm bằng lời mời | Người dùng | team | M |
| UC-TEAM-04 | Quản lý thành viên (xóa, chuyển quyền trưởng nhóm) | Trưởng nhóm | team | S |
| UC-TEAM-05 | Rời nhóm | Thành viên | team | S |
| UC-TEAM-06 | Đặt chính sách giám sát mặc định và ngoại lệ ứng dụng của nhóm | Trưởng nhóm | team | S |
| UC-TEAM-07 | Chọn chế độ LLM và thời gian lưu phiên âm, biên bản của nhóm (C04, C07) | Trưởng nhóm | team | S |

#### Cuộc họp

| Mã | Tên | Actor chính | Service | Ưu tiên |
|---|---|---|---|---|
| UC-MEET-01 | Lên lịch cuộc họp (thời gian, chương trình, người mời, chế độ thu âm, bật camera hay không) | Thành viên nhóm, người tạo là chủ trì (C11) | meeting | M |
| UC-MEET-02 | Sửa, hủy cuộc họp | Chủ trì | meeting | M |
| UC-MEET-03 | Xem lịch và danh sách cuộc họp | Thành viên | meeting | M |
| UC-MEET-04 | Đọc và đồng ý điều khoản ghi âm, giám sát | Người tham gia | meeting | M |
| UC-MEET-05 | Tham gia cuộc họp | Người tham gia | meeting | M |
| UC-MEET-06 | Bắt đầu cuộc họp | Chủ trì | meeting | M |
| UC-MEET-07 | Tạm dừng, tiếp tục ghi âm | Chủ trì | meeting | S |
| UC-MEET-08 | Đánh dấu thời điểm quan trọng | Người tham gia | meeting | C |
| UC-MEET-09 | Kết thúc cuộc họp | Chủ trì | meeting | M |
| UC-MEET-10 | Nhập file ghi âm có sẵn để xử lý | Chủ trì | meeting, ai | S |

#### Phiên âm

| Mã | Tên | Actor chính | Service | Ưu tiên |
|---|---|---|---|---|
| UC-TRANS-01 | Phiên âm trực tiếp, hiển thị theo người nói | Hệ thống, Người tham gia | ai, notification | M |
| UC-TRANS-02 | Xem lại bản phiên âm, nghe lại đoạn audio | Người tham gia | ai | M |
| UC-TRANS-03 | Tìm kiếm trong bản phiên âm | Người tham gia | ai | S |
| UC-TRANS-04 | Sửa lỗi phiên âm, gán tên người nói (chế độ phòng họp) | Chủ trì | ai | C |

#### Biên bản

| Mã | Tên | Actor chính | Service | Ưu tiên |
|---|---|---|---|---|
| UC-SUM-01 | Tự động tạo tóm tắt sau họp | Hệ thống AI | ai, meeting | M |
| UC-SUM-02 | Xem biên bản | Người tham gia | meeting | M |
| UC-SUM-03 | Chỉnh sửa biên bản | Chủ trì | meeting | M |
| UC-SUM-04 | Tạo lại tóm tắt | Chủ trì | meeting, ai | S |
| UC-SUM-05 | Phát hành biên bản | Chủ trì | meeting, notification | M |
| UC-SUM-06 | Xuất biên bản ra Markdown, DOCX, PDF | Người tham gia | meeting | S |
| UC-SUM-07 | Hỏi đáp về nội dung cuộc họp dựa trên phiên âm | Người tham gia | ai | C |

#### Công việc

| Mã | Tên | Actor chính | Service | Ưu tiên |
|---|---|---|---|---|
| UC-TASK-01 | Tự động trích xuất công việc từ cuộc họp | Hệ thống AI | ai, task | M |
| UC-TASK-02 | Duyệt công việc gợi ý (chấp nhận, sửa, loại bỏ) | Chủ trì | task | M |
| UC-TASK-03 | Tạo công việc thủ công | Thành viên | task | S |
| UC-TASK-04 | Giao việc, đổi người phụ trách, đổi hạn | Chủ trì, Trưởng nhóm | task | M |
| UC-TASK-05 | Cập nhật trạng thái công việc | Người phụ trách | task | M |
| UC-TASK-06 | Xem công việc của tôi và của nhóm (lọc, bảng Kanban) | Thành viên | task | M |
| UC-TASK-07 | Nhắc hạn và báo quá hạn | Scheduler | task, notification | S |
| UC-TASK-08 | Xem nguồn gốc công việc (trích đoạn phiên âm) | Thành viên | task, ai | S |

#### Tập trung

| Mã | Tên | Actor chính | Service | Ưu tiên |
|---|---|---|---|---|
| UC-FOCUS-01 | Bật, tắt và cấu hình giám sát cho cuộc họp | Chủ trì | meeting, focus | M |
| UC-FOCUS-02 | Theo dõi tín hiệu tập trung trên máy | Desktop | (client) | M |
| UC-FOCUS-03 | Nhắc riêng người đang làm việc riêng | Desktop | (client) | M |
| UC-FOCUS-04 | Gửi cảnh báo khi vi phạm kéo dài, chủ trì thấy số người đang mất tập trung (C06) | Desktop | focus, notification | M |
| UC-FOCUS-05 | Xem báo cáo tập trung của cuộc họp | Chủ trì | focus | M |
| UC-FOCUS-06 | Xem dữ liệu giám sát của bản thân | Người tham gia | focus | M |
| UC-FOCUS-07 | Giải trình một cảnh báo | Người tham gia | focus | S |
| UC-FOCUS-08 | Xử lý giải trình | Chủ trì | focus | S |

#### Thông báo

| Mã | Tên | Actor chính | Service | Ưu tiên |
|---|---|---|---|---|
| UC-NOTI-01 | Nhận thông báo trong ứng dụng và thông báo hệ điều hành | Người dùng | notification | M |
| UC-NOTI-02 | Nhận email lời mời họp, biên bản, nhắc hạn | Người dùng | notification | S |
| UC-NOTI-03 | Cấu hình kênh nhận thông báo | Người dùng | notification | C |

#### Quản trị

| Mã | Tên | Actor chính | Service | Ưu tiên |
|---|---|---|---|---|
| UC-ADM-01 | Quản lý người dùng (tìm, khóa, mở khóa) | Quản trị viên | auth | M |
| UC-ADM-02 | Cấu hình AI (nhà cung cấp LLM, model STT, prompt) | Quản trị viên | ai | S |
| UC-ADM-03 | Cấu hình ngưỡng giám sát mặc định và danh mục ứng dụng | Quản trị viên | focus | S |
| UC-ADM-04 | Cấu hình thời gian lưu audio, phiên âm, dữ liệu giám sát | Quản trị viên | ai, focus | S |
| UC-ADM-05 | Xem thống kê sử dụng hệ thống | Quản trị viên | (chốt ở đặc tả) | C |

### 11.3. Ma trận quyền tóm tắt

| Hành động | Người dùng | Thành viên | Trưởng nhóm | Chủ trì | Người tham gia | Admin |
|---|---|---|---|---|---|---|
| Tạo nhóm | Có | | | | | |
| Mời, xóa thành viên | | | Có | | | |
| Lên lịch họp | | Có | Có | | | |
| Bắt đầu, kết thúc họp | | | | Có | | |
| Xem phiên âm, biên bản | | | | Có | Có | |
| Sửa, phát hành biên bản | | | | Có | | |
| Duyệt công việc gợi ý | | | | Có | | |
| Cập nhật trạng thái việc | | | Có | Có | | |
| Xem số người mất tập trung trong lúc họp | | | | Có | | |
| Xem báo cáo tập trung từng người sau họp | | | | Có | | |
| Xem dữ liệu tập trung của mình | | | | | Có | |
| Khóa tài khoản | | | | | | Có |

Người phụ trách cập nhật được trạng thái việc của chính mình. Admin không tự động xem được nội dung cuộc họp của nhóm mà admin không tham gia.

---

## 12. Yêu cầu phi chức năng

Các con số dưới là mục tiêu đề xuất để nhóm đo và chốt, chưa phải cam kết.

| Mã | Nhóm | Yêu cầu |
|---|---|---|
| NFR-01 | Độ trễ | Đoạn phiên âm đã chốt hiện trên máy người tham gia trong 3 giây kể từ khi người nói ngừng câu |
| NFR-02 | Thời gian xử lý | Biên bản nháp của cuộc họp 60 phút có trong 5 phút sau khi kết thúc |
| NFR-03 | Chất lượng | Đo tỉ lệ lỗi từ (WER) trên bộ audio họp tiếng Việt nhóm tự ghi; chọn model STT theo kết quả đo |
| NFR-04 | Tài nguyên máy | Khi bật giám sát và thu âm, ứng dụng desktop dùng trung bình không quá 15% CPU trên máy 4 nhân |
| NFR-05 | Quyền riêng tư | Ảnh camera và tên cửa sổ không rời máy người dùng. Audio, phiên âm, dữ liệu giám sát xóa theo hạn lưu cấu hình (C07) |
| NFR-06 | Bảo mật | Theo mục 12 COMMON-ARCHITECTURE; kênh WebSocket kiểm JWT; Electron bật sandbox và context isolation |
| NFR-07 | Chịu lỗi | Mất mạng ngắn không làm mất audio đã thu; job AI lỗi retry được; consumer có DLQ |
| NFR-08 | Khả dụng | Một service AI chậm hoặc lỗi không chặn việc họp, xem lịch, cập nhật công việc |
| NFR-09 | Ngôn ngữ | Giao diện tiếng Việt; phiên âm tiếng Việt là chính, chấp nhận câu xen tiếng Anh |
| NFR-10 | Minh bạch AI | Mọi tóm tắt và công việc gợi ý hiển thị nhãn "do AI tạo" và link tới đoạn phiên âm làm bằng chứng |

---

## 13. Cấu trúc repository

Monorepo theo mục 6 COMMON-ARCHITECTURE, thay `front-end/` bằng `desktop-app/`.

```text
meetmate/
├── pom.xml, mvnw, mvnw.cmd, .mvn/
├── api-gateway/
├── auth-service/
├── team-service/
├── meeting-service/
├── task-service/
├── focus-service/
├── notification-service/
├── ai-service/                     # Python
│   ├── app/
│   │   ├── main.py                 # FastAPI, route REST và /ws/audio
│   │   ├── config.py, security.py, errors.py, store.py
│   │   ├── stt/                    # VAD, faster-whisper, diarization
│   │   ├── llm/                    # LlmProvider và các bản cài
│   │   ├── pipelines/              # summarize.py, extract_tasks.py, chunking.py
│   │   ├── prompts/                # prompt có version
│   │   ├── messaging/              # consumer, outbox publisher
│   │   └── storage.py              # MinIO
│   ├── alembic/, tests/, requirements.txt, Dockerfile
├── desktop-app/                    # Electron + React (mục 5.5)
├── infrastructure/
│   ├── kafka/init-topics.sh
│   ├── keycloak/meetmate-realm.json
│   └── minio/                      # tạo bucket, lifecycle xóa theo hạn
├── docs/
│   ├── api/, architecture/, database/, kafka/, plans/
│   ├── use-cases/                  # đặc tả use case chi tiết
│   ├── ai/                         # prompt, JSON schema, bộ dữ liệu đánh giá
│   ├── local-development.md
│   └── project-clarifications.md
├── docker-compose.yml, docker-compose.local.yml, docker-compose.gpu.yml, .env.sample
├── COMMON-ARCHITECTURE.md
├── SYSTEM-OVERVIEW.md              # tài liệu này
├── README.md, WORKFLOW.md
```

---

## 14. Lộ trình triển khai

Mỗi giai đoạn kết thúc bằng một luồng chạy được qua Gateway, theo bước 7 và 8 mục 5 COMMON-ARCHITECTURE.

| Giai đoạn | Nội dung | Kết quả kiểm chứng |
|---|---|---|
| 1. Nền | Khung repo, compose, Keycloak realm, Gateway, auth-service, team-service, khung desktop (đăng nhập, danh sách nhóm) | Đăng ký, đăng nhập trên desktop, tạo nhóm, mời và tham gia nhóm |
| 2. Họp và phiên âm | meeting-service, ai-service phần realtime, notification-service hub STOMP | Hai máy cùng vào một cuộc họp, thấy phiên âm của nhau theo người nói |
| 3. Biên bản và công việc | Pipeline tóm tắt và trích xuất, biên bản, task-service | Kết thúc họp, nhận biên bản nháp và việc gợi ý, duyệt, phát hành |
| 4. Tập trung | Focus engine trên desktop, focus-service, báo cáo, giải trình | Mở ứng dụng giải trí trong lúc họp, nhận nhắc riêng, chủ trì thấy số người mất tập trung tăng lên |
| 5. Hoàn thiện | Email, nhắc hạn, xuất biên bản, nhập file, admin, đo NFR, đóng gói cài đặt | Bộ cài Windows chạy được trên máy chưa cài môi trường dev |

---

## 15. Quyết định đã chốt

Chủ dự án chốt C01 đến C16 ngày 2026-12-13, C17 và C18 ngày 2026-12-23; C16 thay C14, C18 thay C01. Lý do và ảnh hưởng của từng mục ghi trong [docs/project-clarifications.md](docs/project-clarifications.md).

| Mã | Chủ đề | Chốt |
|---|---|---|
| C01 | Mô hình tham gia họp | Đã được thay bởi C18 |
| C02 | Nguồn audio | Chủ trì chọn chế độ: `PER_DEVICE` (mặc định), `HOST_LOOPBACK`, `ROOM`, `IMPORT`; server bỏ đoạn trùng |
| C03 | Nơi chạy STT | Tự host faster-whisper trong ai-service |
| C04 | LLM | Mỗi nhóm chọn API bên ngoài hoặc model nội bộ; điều khoản ghi rõ khi nội dung gửi ra ngoài |
| C05 | Tín hiệu mặc định | S1 và S4 bật mặc định; camera (S2, S3) tùy chọn theo cuộc họp |
| C06 | Chủ trì thấy gì | Số người mất tập trung trong lúc họp, chi tiết từng người sau họp |
| C07 | Thời gian lưu | Audio ngắn nhất; phiên âm và biên bản theo cài đặt nhóm; dữ liệu giám sát xóa sau hạn giải trình |
| C08 | Phiên đăng nhập desktop | Refresh token trong body, main process mã hóa bằng `safeStorage` |
| C09 | Hệ điều hành | Windows trước, macOS sau |
| C10 | Renderer | Vite + React Router |
| C11 | Ai tạo cuộc họp | Mọi thành viên nhóm, người tạo là chủ trì |
| C12 | Đồng bộ lịch ngoài | Không ở giai đoạn đầu |
| C13 | Số ngày lưu | Audio 7 ngày (admin chỉnh 0 đến 30); giải trình 7 ngày, chủ trì xử lý thêm 7 ngày; phiên âm mặc định 90 ngày (30, 90, 180, 365); biên bản mặc định không tự xóa (180, 365, không tự xóa) |
| C14 | Máy chạy STT | Đã được thay bởi C16 |
| C15 | Giá trị trong đặc tả use case | V01 đến V16 theo đề xuất (OTP, giới hạn nhóm, thời lượng họp, quyền xem, ngưỡng tập trung, nhắc hạn...) |
| C16 | Máy chạy STT | Dev và demo trên laptop RTX 3050 4 GB của nhóm; STT chạy GPU, model cỡ vừa `int8` chốt sau khi đo; pyannote chuyển CPU được khi thiếu VRAM; dự phòng thuê GPU theo giờ. Thay C14 |
| C17 | Vai trò trong nhóm | Trưởng nhóm, phó nhóm, thư ký, thành viên; chỉ trưởng nhóm gán |
| C18 | Mô hình tham gia họp | Gọi video trong MeetMate qua LiveKit Cloud, hoặc link họp ngoài; chủ trì chọn. Thay C01 |

Việc còn lại sau C16: đo các model STT trên laptop để chốt model, chọn laptop làm máy demo.

---

## 16. Bộ tài liệu đặc tả sẽ viết

| Tài liệu | Nội dung | Phụ thuộc |
|---|---|---|
| `docs/project-clarifications.md` | Đã có C01 đến C18 (C16 thay C14, C18 thay C01); quyết định mới thêm từ C19 | Tài liệu này |
| [docs/use-cases/](docs/use-cases/README.md) | Đã có bản 0.2: 57 use case, mỗi nhóm chức năng một file; actor, tiền điều kiện, luồng chính, luồng thay thế, ngoại lệ, hậu điều kiện, quy tắc nghiệp vụ, màn hình; giá trị V01 đến V16 đã chốt ở C15 | Decision log |
| `services.md` | Không tạo riêng: mục lục endpoint theo mẫu `Method, Path, Quyền, Use case` nằm trong `docs/api/README.md` | |
| [docs/api/](docs/api/README.md) | Đã có bản 0.1: OpenAPI 3.0.3 cho 7 service, quy ước chung, bảng route Gateway, REST nội bộ, giao thức `/ws/audio` và `/ws/realtime`. Mục lục endpoint trong README của thư mục này thay cho `services.md` | Use case |
| [docs/kafka/](docs/kafka/events.md) | Đã có bản 0.1: 29 topic với payload, điều kiện phát, ví dụ JSON; sơ đồ luồng `flows.md`; mẫu `samples/*.json` | Use case, OpenAPI |
| [docs/database/](docs/database/README.md) | Đã có bản 0.1: `init.sql` và README (ERD, ràng buộc, quy tắc ghi, ánh xạ OpenAPI) cho 7 database, 61 bảng; đã chạy thử trên MySQL 8.0 | Use case, OpenAPI, Kafka contract |
| [docs/ai/](docs/ai/README.md) | Đã có bản 0.1: prompt `summary-v1`, `extraction-v1`, `qa-v1`; JSON schema đầu ra; bước kiểm tra sau LLM; cách đánh giá; cuộc họp mẫu `sprint-3` | Use case nhóm SUM, TASK |
| [docs/architecture/focus-engine.md](docs/architecture/focus-engine.md) | Đã có bản 0.1: thành phần trên desktop, điều kiện từng tín hiệu, bộ đếm và ngưỡng V14, danh mục seed, công thức tỉ lệ tập trung, quyền riêng tư, kịch bản test | C05, C06, V14 |
| [docs/architecture/desktop.md](docs/architecture/desktop.md) | Đã có bản 0.1: process, cấu hình bảo mật Electron, kênh IPC, phiên đăng nhập, realtime, thu âm, nhập file, deep link, đóng gói và cập nhật | C02, C08, C09, C10 |
| [docs/local-development.md](docs/local-development.md) | Đã có bản 0.1, viết trước khi có code: hai cách chạy, biến môi trường, Keycloak, tài khoản demo, kiểm hệ thống, GPU laptop và máy demo (chưa chọn), lỗi hay gặp | C09, C16, mục 19 COMMON-ARCHITECTURE |
| [docs/plans/phase-1.md](docs/plans/phase-1.md) | Đã có bản 0.1: kế hoạch giai đoạn 1, chia việc 4 người, mốc M1 đến M4, kiểm chứng, bảng đối chiếu với code | Lộ trình mục 14, OpenAPI auth và team |
| [docs/architecture/service-skeleton.md](docs/architecture/service-skeleton.md) | Đã có bản 0.1: khung code của Gateway, 6 service Java và ai-service; chưa chạy thử bằng Docker | Mục 8, 9, 12, 13 COMMON-ARCHITECTURE, docs/kafka/events.md |
| Thiết kế giao diện | Danh sách màn hình và luồng chuyển màn hình | Use case |
