# Kế hoạch giai đoạn 1: Nền

Giai đoạn 1 dựng khung repo, hạ tầng, Gateway, auth-service, team-service và khung desktop. Kết thúc giai đoạn, người dùng đăng ký, đăng nhập trên desktop, tạo nhóm, mời và tham gia nhóm qua Gateway (mục 14 SYSTEM-OVERVIEW). Tài liệu này ghi việc của từng người trong giai đoạn 1, thứ tự làm, mốc kiểm chứng và bảng đối chiếu với code. Danh sách việc theo từng use case, tiến độ và link PR nằm ở file sheet chia việc `MeetMate-chia-viec.xlsx` do trưởng nhóm giữ.

| Phiên bản | Ngày | Trạng thái |
|---|---|---|
| 0.1 | 2026-12-13 | Bản nháp. Chưa gán tên người và ngày cho các mốc |
| 0.2 | 2026-12-13 | Gán tên người theo file chia việc. Bốn người làm song song phần của mình. Chưa có ngày cho các mốc |
| 0.3 | 2026-12-13 | Chuyển api-gateway từ Minh sang Duy |
| 0.4 | 2026-12-13 | Mỗi người một nhánh `dev/<tên>`; trưởng nhóm review mọi PR (WORKFLOW.md) |

Nguồn: [SYSTEM-OVERVIEW](../../SYSTEM-OVERVIEW.md) mục 13 và 14, [COMMON-ARCHITECTURE](../../COMMON-ARCHITECTURE.md) mục 5, 19, 23, 24, [01-auth.md](../use-cases/01-auth.md), [02-team.md](../use-cases/02-team.md), [OpenAPI auth](../api/auth-service-openapi.yaml), [OpenAPI team](../api/team-service-openapi.yaml), [Kafka](../kafka/events.md), [database](../database/README.md), [desktop.md](../architecture/desktop.md), [local-development.md](../local-development.md).

## Tiêu chí xong

Giai đoạn 1 xong khi kịch bản dưới chạy được trên máy sạch: clone repo, làm theo local-development.md, không sửa tay gì thêm.

1. `docker compose -f docker-compose.yml -f docker-compose.gpu.yml up -d --build` lên đủ container, `kafka-init` thoát với mã 0.
2. Đăng ký tài khoản mới trên desktop, nhận OTP ở Mailpit, vào được SCR-05.
3. Đăng xuất, đăng nhập lại. Tắt app, mở lại vẫn còn phiên (refresh token trong `session.bin`).
4. Sửa tên hiển thị ở SCR-04.
5. Tạo nhóm "Nhóm thử". Mời `minh@meetmate.local` bằng email; Mailpit có email mời.
6. Đăng nhập Minh ở instance thứ hai, thấy lời mời ở SCR-05, chấp nhận.
7. Hà tham gia bằng mã mời.
8. Trưởng nhóm thấy 3 thành viên ở SCR-06, chuyển quyền trưởng nhóm cho Minh. Hà rời nhóm.
9. Đổi mật khẩu bằng luồng quên mật khẩu, đăng nhập bằng mật khẩu mới.

Bước 5 cần notification-service bản tối thiểu (phần của Minh). Nếu phần đó trễ, bước 5 vẫn đạt khi lời mời hiện ở SCR-05; email bổ sung ở giai đoạn 2.

## Phạm vi

| Use case | Vào giai đoạn 1 | Ghi chú |
|---|---|---|
| UC-AUTH-01 Đăng ký bằng email và OTP | Có | Email OTP do auth-service gửi thẳng qua SMTP |
| UC-AUTH-02 Đăng nhập | Có | Endpoint `/auth/desktop/*` (C08) |
| UC-AUTH-03 Đăng xuất | Có | |
| UC-AUTH-04 Quên và đặt lại mật khẩu | Có | Dùng chung phần OTP với UC-AUTH-01 |
| UC-AUTH-05 Hồ sơ | Có | Ảnh đại diện lưu MinIO; Minh làm sau cùng trong phần auth |
| UC-TEAM-01 đến UC-TEAM-05 | Có | |
| UC-TEAM-06 Chính sách giám sát nhóm | Một phần | Tạo `team_focus_policies` mặc định khi tạo nhóm. Endpoint và SCR-07 ở giai đoạn 4, vì cần danh mục ứng dụng của focus-service |
| UC-TEAM-07 Chế độ LLM, thời gian lưu | Một phần | Tạo `team_settings` mặc định khi tạo nhóm, `llm_mode = EXTERNAL_API` (C04). Endpoint và SCR-07 ở giai đoạn 3, vì cần `/internal/llm-modes` của ai-service |
| UC-ADM-01 Quản lý người dùng | Backend, nếu kịp | Khóa tài khoản ảnh hưởng đăng nhập (`ACCOUNT_DISABLED`). Màn hình SCR-19 ở giai đoạn 5 |
| UC-ADM-05 Thống kê | Không | Giai đoạn 5 |

| Thành phần | Vào giai đoạn 1 |
|---|---|
| Endpoint `/internal/users/batch` của auth | Có, team-service cần để lấy tên thành viên |
| Endpoint `/internal/teams/**` của team | Có, làm sớm trong phần team vì Duy dùng cho meeting-service |
| Topic `user.registered`, `team.member-invited`, `team.member-joined`, `team.member-removed` | Phát qua outbox. Consumer ở notification-service bản tối thiểu |
| Realm Keycloak | Đủ client cho cả 7 service ngay từ đầu, để giai đoạn sau không phải sửa realm |
| `init-topics.sh` | Đủ 29 topic và 5 DLQ |
| Compose | Hạ tầng đầy đủ. Service và MySQL chỉ thêm cho service đã có module |
| Desktop | SCR-01 đến SCR-06, vỏ Electron theo desktop.md |

## Chia việc

Mỗi người phụ trách service của mình từ đầu đến cuối dự án và làm độc lập, song song ngay từ giai đoạn 1. Giai đoạn chỉ là mốc ghép thử các phần với nhau, không bắt ai chờ ai. Phần của ai chưa xong thì người khác dùng mock hoặc message mẫu (mục "Làm song song").

| Người | Phụ trách cả dự án | Việc trong giai đoạn 1 |
|---|---|---|
| Minh | Hạ tầng, auth-service, team-service, notification-service; màn hình SCR-01 đến SCR-07, SCR-18 | Chạy thử khung, CI, auth-service, team-service, notification tối thiểu, màn hình SCR-01 đến SCR-06 |
| Duy | api-gateway, meeting-service, task-service; màn hình cuộc họp, biên bản, công việc | Nhận và đối chiếu Gateway; bắt đầu meeting-service: lên lịch, sửa, hủy, xem cuộc họp |
| Nam | ai-service; màn hình phiên âm, hỏi đáp | Thử STT trên GPU, ghi kết quả đo |
| Trường | focus-service, khung desktop-app, focus engine | Vỏ Electron, IPC, phiên đăng nhập, api client và layout chung |

Mỗi người tự làm màn hình desktop cho use case của mình, gắn vào khung của Trường. Mỗi phần làm theo lát dọc (mục 5 bước 7 COMMON-ARCHITECTURE): migration, entity, repository, service, controller, route Gateway, rồi màn hình nếu có.

Mỗi người làm trên một nhánh cố định: `dev/minh`, `dev/duy`, `dev/nam`, `dev/truong`. Xong một việc thì mở pull request từ nhánh đó vào `main`. Trưởng nhóm review mọi PR; PR của trưởng nhóm do người được chọn ở trang Tổng quan của file chia việc review. Người làm dán link PR vào file chia việc, người review ghi kết quả và comment bên cạnh. Quy trình đầy đủ ở [WORKFLOW.md](../../WORKFLOW.md), bản tóm tắt ở trang "Quy trình Git" của file chia việc.

### Minh: hạ tầng, notification tối thiểu

Khung repo, compose, `init-topics.sh`, realm Keycloak, bucket MinIO và seed demo đã dựng sẵn ở commit `5bf8b65` (xem docs/architecture/service-skeleton.md). Minh giữ phần này và làm tiếp các việc dưới.

| Việc | Đầu ra |
|---|---|
| Chạy thử khung | `docker compose up -d --build` lên đủ container; Flyway chạy xong 7 database; Keycloak import realm; `kafka-init` thoát với mã 0. Phần Gateway chạy thử cùng Duy |
| notification-service tối thiểu | Consumer `user.registered` ghi `user_directory`; consumer `team.member-invited` gửi email `TEAM_INVITED` qua Mailpit, ghi `email_deliveries`; dedup `processed_events`; DLQ `notification.dlq` |
| CI và bảo vệ nhánh | Cài GitHub theo mục "Cài đặt GitHub" của WORKFLOW.md: `main` bắt buộc PR và ít nhất 1 approve, chỉ cho merge commit. GitHub Actions chạy `.\mvnw.cmd -B verify`, pytest của ai-service, `npm run lint` và `npm run build` của desktop |

Thông báo trong app, STOMP và các loại thông báo khác của notification-service ở giai đoạn 2.

### Minh: auth-service

| Việc | Đầu ra |
|---|---|
| Nền | Module theo mục 24.1 COMMON-ARCHITECTURE: `common`, `exception`, `SecurityConfig`, `V1__init.sql` từ docs/database/auth/init.sql |
| Keycloak client | Lớp gọi Keycloak: password grant, refresh, logout, admin API tạo user, đặt mật khẩu, khóa và mở khóa |
| OTP | `otp_challenges` theo V01: 6 chữ số, 5 phút, sai tối đa 5 lần, gửi lại sau 60 giây, tối đa 5 lần mỗi giờ. Gửi email qua SMTP ngoài transaction |
| Endpoint | `/auth/register/otp`, `/register/verify`, `/register`; `/auth/desktop/login`, `/refresh`, `/logout`; `/auth/password/forgot`, `/verify`, `/reset`; `/me` GET, PATCH; `/me/avatar`; `/me/password`; `/internal/users/batch` |
| Khóa tạm | Đăng nhập sai 5 lần liên tiếp khóa 15 phút (V03), trả 423 kèm `retryAfterSeconds` |
| Outbox | `user.registered` trong transaction tạo `user_profiles` |
| Admin, nếu kịp | `/admin/users`, `/admin/users/{id}`, `/disable`, `/enable`, ghi `admin_audit_logs` |

### Minh: team-service

| Việc | Đầu ra |
|---|---|
| Nền | Như auth-service, `V1__init.sql` từ docs/database/team/init.sql |
| Tạo nhóm | `teams`, `team_members` (người tạo là `OWNER`), `team_settings` và `team_focus_policies` mặc định trong cùng transaction |
| Endpoint | `/teams` GET, POST; `/teams/{id}` GET, PATCH; `/teams/join`; `/members`; `/members/{userId}` DELETE; `/ownership-transfer`; `/leave`; `/invitations` GET, POST; `/revoke`; `/resend`; `/invite-code` POST, DELETE; `/team-invitations/me`; `/accept`; `/decline` |
| Quy tắc | Tối đa 50 thành viên (V04); mã mời 8 ký tự, lời mời và mã hiệu lực 7 ngày (V05); `OWNER` không rời nhóm khi chưa chuyển quyền (`OWNER_CANNOT_LEAVE`), không tự xóa mình (`CANNOT_REMOVE_SELF`) |
| Tên thành viên | Gọi auth `/internal/users/batch` bằng token `client_credentials`, có timeout và cache ngắn |
| Outbox | `team.member-invited`, `team.member-joined`, `team.member-removed` |
| Nội bộ | `/internal/teams/{id}/members`, `/members/{userId}`, `/meeting-defaults`. Duy dùng cho meeting-service nên làm sớm trong phần team |

### Minh: màn hình

| Việc | Đầu ra |
|---|---|
| Màn hình | SCR-01 đăng nhập, SCR-02 đăng ký và OTP, SCR-03 quên mật khẩu, SCR-04 hồ sơ, SCR-05 danh sách nhóm và lời mời, SCR-06 chi tiết nhóm |
| Cách làm | Dùng layout, router, api client và kênh IPC `auth:*` của Trường. Trước khi khung xong, dựng giao diện với mock sinh từ OpenAPI |

### Duy: api-gateway

Khung Gateway đã code xong ở commit `5bf8b65`, build và test qua, nhưng chưa chạy thử trong Docker và chưa đối chiếu với tài liệu. Duy nhận và giữ phần này trong cả dự án.

| Việc | Đầu ra |
|---|---|
| Đối chiếu | Route theo bảng ở docs/api/README.md, kiểm JWT, `ADMIN` cho `/api/v1/admin/**`, `denyAll` cho `/internal/**`, `X-Request-Id`. CORS cho dev server Vite `http://localhost:5173`. Bản đóng gói tải giao diện từ `file://`, gửi `Origin: file://` khi mở WebSocket; Gateway và notification-service cho origin này từ NEN-GW-04 |
| Chạy thử ở M1 | Cùng Minh: Gateway trả `UP`, kiểm được token user demo, gọi `/internal/**` qua Gateway bị chặn, gọi `/admin/**` bằng `USER` bị 403 |
| Giữ route | Thêm route khi service mở endpoint hoặc WebSocket mới; review PR có sửa route của người khác |

Giai đoạn 5 Duy thay luật theo tiền tố bằng luật theo method và path, thêm timeout riêng cho upload và LLM, chốt CORS cho bản đóng gói.

### Duy: bắt đầu meeting-service

Phần meeting-service không nằm trong tiêu chí xong của giai đoạn 1. Duy làm sớm để giai đoạn 2 chỉ còn ghép với ai-service và desktop.

| Việc | Đầu ra |
|---|---|
| Nền | Entity, repository theo docs/database/meeting; `V1__init.sql` đã có trong khung |
| Lên lịch, sửa, hủy, xem | UC-MEET-01, UC-MEET-02, UC-MEET-03 theo docs/api/meeting-service-openapi.yaml; outbox `meeting.scheduled`, `meeting.updated`, `meeting.cancelled` |
| Gọi team-service | Client cho `/internal/teams/{id}/members/{userId}` và `/meeting-defaults`. Khi team-service chưa xong, test bằng mock sinh từ docs/api/team-service-openapi.yaml |
| Nghe `team.member-removed` | Consumer bỏ người khỏi cuộc họp chưa kết thúc; dedup `processed_events`; test bằng docs/kafka/samples/team.member-removed.json |

### Nam: thử STT trên GPU

Phiên âm trực tiếp là phần rủi ro lớn nhất của dự án, nên Nam đo trước khi viết ai-service thật.

| Việc | Đầu ra |
|---|---|
| Thử STT | faster-whisper bản `small` `int8` trên RTX 3050 4 GB, chạy cùng pyannote, với file mẫu ở docs/ai/examples |
| Đo | Độ trễ mỗi đoạn, VRAM, chất lượng phiên âm tiếng Việt; ghi vào docs/ai/evaluation.md |
| Đề xuất | Nếu kết quả không đạt, đề xuất model hoặc cách chạy khác để nhóm chốt trước giai đoạn 2 |
| Nếu kịp | Dockerfile ai-service dùng image có CUDA và cuDNN, kiểm với docker-compose.gpu.yml |

### Trường: khung desktop

| Việc | Đầu ra |
|---|---|
| Vỏ Electron | electron-vite, cấu trúc thư mục theo desktop.md, `webPreferences`, CSP, chặn điều hướng, quyền thiết bị, fuses |
| IPC | `src/shared/ipc.ts` với các kênh `auth:*`; kiểm tham số bằng Zod; preload công bố `window.meetmate` |
| Phiên đăng nhập | `TokenStore` với `safeStorage`, `AuthManager` có khóa refresh, sự kiện `auth:token-refreshed`, `auth:session-ended` |
| Renderer | React Router, layout, TanStack Query, api client theo mục 17 COMMON-ARCHITECTURE và desktop.md, bảng lỗi theo `code`, `useAction` |
| Hướng dẫn | Ghi cách thêm một màn hình mới vào khung, để Minh, Duy, Nam tự gắn màn hình của mình |
| Hồ sơ dev | Biến `MEETMATE_PROFILE` để chạy hai tài khoản trên một máy |
| Kiểm | Vitest cho adapter, schema IPC, khóa refresh; checklist bảo mật trong desktop.md phần áp dụng được |

Tray, thông báo Windows, deep link và updater ở giai đoạn 5. Khung xong ở M2 thì Trường bắt đầu focus-service và focus engine, không chờ giai đoạn 4.

## Thứ tự và mốc

```mermaid
flowchart LR
    A1[Minh: chạy thử khung, nền auth, nền team] --> M1{{M1: khung chạy}}
    D1[Trường: vỏ Electron, IPC, api client] --> M1
    M1 --> B2[Minh: đăng ký, đăng nhập, hồ sơ, SCR-01 đến SCR-04]
    B2 --> M2{{M2: đăng nhập trên desktop}}
    M1 --> A2[Minh: notification tối thiểu]
    M1 --> G1[Duy: Gateway đủ route, đối chiếu docs]
    G1 --> M2
    M2 --> C2[Minh: nhóm, lời mời, thành viên, SCR-05, SCR-06]
    A2 --> M3{{M3: nhóm trên desktop}}
    C2 --> M3
    M3 --> M4{{M4: kiểm chứng giai đoạn 1}}
    E1[Duy: meeting-service với mock team] -.-> G2[[Giai đoạn 2]]
    F1[Nam: thử STT trên GPU] -.-> G2
    M2 -.-> T2[Trường: bắt đầu focus-service] -.-> G2
```

| Mốc | Xong khi | Ngày |
|---|---|---|
| M1. Khung chạy | `docker compose up` lên hạ tầng và các service rỗng; Gateway trả `UP`; desktop mở cửa sổ SCR-01; mỗi service đọc được token của user demo | Chưa gán |
| M2. Đăng nhập | Bước 2 đến 4 của kịch bản chạy qua Gateway | Chưa gán |
| M3. Nhóm | Bước 5 đến 8 chạy qua Gateway | Chưa gán |
| M4. Kiểm chứng | Cả kịch bản và bảng kiểm chứng dưới đạt trên máy sạch | Chưa gán |

Đường nét đứt là việc làm song song, không chặn mốc nào của giai đoạn 1. Ngày của mốc M4 là deadline giai đoạn 1 trong file chia việc.

### Làm song song

Không ai phải chờ phần của người khác:

- Minh, Duy chạy service bằng IDE với `docker-compose.local.yml`, chỉ có hạ tầng trong Docker.
- Khi cần gọi service chưa xong, dùng mock sinh từ OpenAPI, ví dụ `npx @stoplight/prism-cli mock docs/api/team-service-openapi.yaml`. Màn hình cũng dựng với mock trước. Mốc M2 và M3 phải chạy với service thật.
- Consumer Kafka test bằng message mẫu ở docs/kafka/samples/, không cần service phát chạy thật.
- Đổi hợp đồng (OpenAPI, Kafka, database) thì sửa docs/ trước, trong cùng PR, và cần người phụ trách bên bị ảnh hưởng approve.

## Kiểm chứng

Theo mục 23.3 COMMON-ARCHITECTURE, làm ở M4. Mỗi dòng ghi người kiểm và kết quả vào bảng đối chiếu.

| Nhóm | Kiểm |
|---|---|
| Build | `.\mvnw.cmd clean verify` qua; `npm --prefix desktop-app run lint` và `run build` qua |
| Luồng | Kịch bản ở mục "Tiêu chí xong" chạy qua Gateway; xem dữ liệu trong MySQL, message trong Kafka UI, email trong Mailpit |
| Quyền | Gọi `/admin/**` bằng `USER` bị 403; thành viên gọi endpoint chỉ trưởng nhóm được dùng bị 403; gọi `/internal/**` qua Gateway bị chặn; token của service không có trong `x-allowed-callers` bị 403 |
| Token | Access token hết hạn giữa chừng: desktop tự làm mới, người dùng không thấy lỗi. Refresh token đã dùng gửi lại: 401 `INVALID_REFRESH_TOKEN` |
| Giá trị chốt | OTP sai 5 lần, gửi lại trước 60 giây, quá 5 lần mỗi giờ (V01); mật khẩu yếu (V02); sai mật khẩu 5 lần (V03); thành viên thứ 51 (V04); mã mời hết hạn (V05) |
| Gửi lặp | Bấm đúp "Tạo nhóm", "Chấp nhận lời mời": chỉ một bản ghi, nút bị khóa khi đang gửi |
| Kafka | Tắt Kafka, tạo nhóm và mời; bật lại: outbox gửi bù, email mời đến một lần. Gửi lại cùng message: notification-service không gửi email hai lần |
| Bảo mật desktop | Các mục áp dụng được trong checklist của desktop.md |
| Log | Không có mật khẩu, OTP, token trong log của service và desktop |

## Bảng đối chiếu với code

Cập nhật khi xong từng phần. "Đã đối chiếu" nghĩa là đã so code với OpenAPI, Kafka contract và database, sửa chỗ lệch ở code hoặc tài liệu.

| Phần | Người | Đã code | Đã đối chiếu | Ghi chú |
|---|---|---|---|---|
| Khung repo, compose, `.env.sample` | Minh | Có | Chưa | Dựng sẵn cả 6 service Java và ai-service (xem docs/architecture/service-skeleton.md) |
| `init-topics.sh` | Minh | Có | Chưa | |
| Realm Keycloak, seed | Minh | Có | Chưa | |
| api-gateway | Duy | Có | Chưa | Route và quyền theo tiền tố path |
| notification-service tối thiểu | Minh | Chưa | Chưa | |
| auth-service: đăng ký, OTP | Minh | Chưa | Chưa | |
| auth-service: đăng nhập, refresh, đăng xuất | Minh | Chưa | Chưa | |
| auth-service: hồ sơ, ảnh, đổi mật khẩu | Minh | Chưa | Chưa | |
| auth-service: quên mật khẩu | Minh | Chưa | Chưa | |
| auth-service: `/internal/users/batch` | Minh | Chưa | Chưa | |
| auth-service: admin | Minh | Chưa | Chưa | Nếu kịp |
| team-service: nhóm, cài đặt mặc định | Minh | Chưa | Chưa | |
| team-service: lời mời, mã mời | Minh | Chưa | Chưa | |
| team-service: thành viên, chuyển quyền, rời nhóm | Minh | Chưa | Chưa | |
| team-service: `/internal/teams/**` | Minh | Chưa | Chưa | |
| desktop: vỏ Electron, IPC, phiên đăng nhập | Trường | Chưa | Chưa | |
| desktop: SCR-01 đến SCR-04 | Minh | Chưa | Chưa | |
| desktop: SCR-05, SCR-06 | Minh | Chưa | Chưa | |
| meeting-service: lên lịch, sửa, hủy, xem | Duy | Chưa | Chưa | Làm song song, ghép ở giai đoạn 2 |
| Thử STT trên GPU | Nam | Chưa | Không áp dụng | Kết quả ở docs/ai/evaluation.md |

## Câu hỏi cần nhóm chốt

| Câu hỏi | Vì sao cần | Đề xuất |
|---|---|---|
| Ngày cho từng mốc | Mốc chưa có ngày thì khó biết trễ | Trưởng nhóm điền deadline giai đoạn ở trang Tổng quan của file chia việc, rồi chép ngày M1 đến M4 vào đây |
| Giữ test tự động ở mức nào | Mục 23.3 COMMON-ARCHITECTURE để dự án quyết định | Unit test cho `ServiceImpl` và `SecurityConfig` của mỗi service, Vitest cho phần desktop đã ghi ở trên |

Đã chốt ngày 2026-12-13, cần ghi vào decision log từ C17:

| Nội dung | Quyết định |
|---|---|
| Người phụ trách | Minh: hạ tầng, auth, team, notification. Duy: api-gateway, meeting, task. Nam: ai-service. Trường: focus-service, khung desktop, focus engine |
| Cách làm | Mỗi người làm độc lập, song song phần của mình; giai đoạn là mốc ghép thử |
| Git | Mỗi người một nhánh cố định `dev/<tên>`, mỗi nhánh một PR mở tại một thời điểm, merge bằng merge commit. Trưởng nhóm review mọi PR. Link PR và kết quả review ghi ở file chia việc |
