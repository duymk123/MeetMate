# Kế hoạch giai đoạn 1: Nền

Giai đoạn 1 dựng khung repo, hạ tầng, Gateway, auth-service, team-service và khung desktop. Kết thúc giai đoạn, người dùng đăng ký, đăng nhập trên desktop, tạo nhóm, mời và tham gia nhóm qua Gateway (mục 14 SYSTEM-OVERVIEW). Tài liệu này chia việc cho 4 thành viên, ghi thứ tự làm, mốc kiểm chứng và bảng đối chiếu với code.

| Phiên bản | Ngày | Trạng thái |
|---|---|---|
| 0.1 | 2026-12-13 | Bản nháp. Chưa gán tên người và ngày cho các mốc |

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

Bước 5 cần notification-service bản tối thiểu (mục "Người A"). Nếu phần đó trễ, bước 5 vẫn đạt khi lời mời hiện ở SCR-05; email bổ sung ở giai đoạn 2.

## Phạm vi

| Use case | Vào giai đoạn 1 | Ghi chú |
|---|---|---|
| UC-AUTH-01 Đăng ký bằng email và OTP | Có | Email OTP do auth-service gửi thẳng qua SMTP |
| UC-AUTH-02 Đăng nhập | Có | Endpoint `/auth/desktop/*` (C08) |
| UC-AUTH-03 Đăng xuất | Có | |
| UC-AUTH-04 Quên và đặt lại mật khẩu | Có | Dùng chung phần OTP với UC-AUTH-01 |
| UC-AUTH-05 Hồ sơ | Có | Ảnh đại diện lưu MinIO; làm sau cùng trong phần của người B |
| UC-TEAM-01 đến UC-TEAM-05 | Có | |
| UC-TEAM-06 Chính sách giám sát nhóm | Một phần | Tạo `team_focus_policies` mặc định khi tạo nhóm. Endpoint và SCR-07 ở giai đoạn 4, vì cần danh mục ứng dụng của focus-service |
| UC-TEAM-07 Chế độ LLM, thời gian lưu | Một phần | Tạo `team_settings` mặc định khi tạo nhóm, `llm_mode = EXTERNAL_API` (C04). Endpoint và SCR-07 ở giai đoạn 3, vì cần `/internal/llm-modes` của ai-service |
| UC-ADM-01 Quản lý người dùng | Backend, nếu kịp | Khóa tài khoản ảnh hưởng đăng nhập (`ACCOUNT_DISABLED`). Màn hình SCR-19 ở giai đoạn 5 |
| UC-ADM-05 Thống kê | Không | Giai đoạn 5 |

| Thành phần | Vào giai đoạn 1 |
|---|---|
| Endpoint `/internal/users/batch` của auth | Có, team-service cần để lấy tên thành viên |
| Endpoint `/internal/teams/**` của team | Có, làm cuối giai đoạn. meeting-service dùng ở giai đoạn 2 |
| Topic `user.registered`, `team.member-invited`, `team.member-joined`, `team.member-removed` | Phát qua outbox. Consumer ở notification-service bản tối thiểu |
| Realm Keycloak | Đủ client cho cả 7 service ngay từ đầu, để giai đoạn sau không phải sửa realm |
| `init-topics.sh` | Đủ 29 topic và 5 DLQ |
| Compose | Hạ tầng đầy đủ. Service và MySQL chỉ thêm cho service đã có module |
| Desktop | SCR-01 đến SCR-06, vỏ Electron theo desktop.md |

## Chia việc

Bốn phần dưới làm song song được. Mỗi người làm theo lát dọc (mục 5 bước 7 COMMON-ARCHITECTURE): migration, entity, repository, service, controller, route Gateway, rồi màn hình nếu có.

### Người A: hạ tầng, Gateway, notification tối thiểu

| Việc | Đầu ra |
|---|---|
| Khung repo | POM gốc nhiều module, Maven Wrapper, `.gitattributes` (`*.sh text eol=lf`), `.gitignore` bổ sung, `.dockerignore`, `.env.sample` theo local-development.md |
| Compose | `docker-compose.yml`, `docker-compose.local.yml`, `docker-compose.gpu.yml` (khung, chưa có ai-service). Kafka, Kafka UI, Keycloak và Postgres, Mailpit, MinIO, MySQL của auth, team, notification |
| Kafka | `infrastructure/kafka/init-topics.sh` theo docs/kafka/events.md: 29 topic, 5 DLQ, `transcript.segment-finalized` 6 partition |
| Keycloak | `infrastructure/keycloak/meetmate-realm.json`: realm role `USER`, `ADMIN`; audience mapper `meetmate-api`; client confidential cho auth-service bật direct access grant; client `client_credentials` cho từng service với role `SVC_<TÊN>`; 4 user demo với `sub` cố định |
| MinIO | `infrastructure/minio/`: tạo bucket lúc khởi động |
| Seed | `db/demo/R__demo_seed.sql` trong auth, team, notification, chạy với profile `demo`: `user_profiles` của 4 user demo, "Nhóm demo" với 3 thành viên, `user_directory` |
| api-gateway | Route theo bảng ở docs/api/README.md, kiểm JWT, `ADMIN` cho `/api/v1/admin/**`, `denyAll` cho `/internal/**`, `X-Request-Id`. CORS cho dev server Vite `http://localhost:5173`. Bản đóng gói tải giao diện từ `file://` nên gửi `Origin: null`; cách xử lý chốt khi đóng gói ở giai đoạn 5 |
| notification-service tối thiểu | Consumer `user.registered` ghi `user_directory`; consumer `team.member-invited` gửi email `TEAM_INVITED` qua Mailpit, ghi `email_deliveries`; dedup `processed_events`; DLQ `notification.dlq` |
| CI, nếu kịp | GitHub Actions chạy `.\mvnw.cmd -B verify` và `npm run lint`, `npm run build` của desktop khi push |

Thông báo trong app, STOMP và các loại thông báo khác của notification-service ở giai đoạn 2.

### Người B: auth-service

| Việc | Đầu ra |
|---|---|
| Nền | Module theo mục 24.1 COMMON-ARCHITECTURE: `common`, `exception`, `SecurityConfig`, `V1__init.sql` từ docs/database/auth/init.sql |
| Keycloak client | Lớp gọi Keycloak: password grant, refresh, logout, admin API tạo user, đặt mật khẩu, khóa và mở khóa |
| OTP | `otp_challenges` theo V01: 6 chữ số, 5 phút, sai tối đa 5 lần, gửi lại sau 60 giây, tối đa 5 lần mỗi giờ. Gửi email qua SMTP ngoài transaction |
| Endpoint | `/auth/register/otp`, `/register/verify`, `/register`; `/auth/desktop/login`, `/refresh`, `/logout`; `/auth/password/forgot`, `/verify`, `/reset`; `/me` GET, PATCH; `/me/avatar`; `/me/password`; `/internal/users/batch` |
| Khóa tạm | Đăng nhập sai 5 lần liên tiếp khóa 15 phút (V03), trả 423 kèm `retryAfterSeconds` |
| Outbox | `user.registered` trong transaction tạo `user_profiles` |
| Admin, nếu kịp | `/admin/users`, `/admin/users/{id}`, `/disable`, `/enable`, ghi `admin_audit_logs` |

### Người C: team-service

| Việc | Đầu ra |
|---|---|
| Nền | Như người B, `V1__init.sql` từ docs/database/team/init.sql |
| Tạo nhóm | `teams`, `team_members` (người tạo là `OWNER`), `team_settings` và `team_focus_policies` mặc định trong cùng transaction |
| Endpoint | `/teams` GET, POST; `/teams/{id}` GET, PATCH; `/teams/join`; `/members`; `/members/{userId}` DELETE; `/ownership-transfer`; `/leave`; `/invitations` GET, POST; `/revoke`; `/resend`; `/invite-code` POST, DELETE; `/team-invitations/me`; `/accept`; `/decline` |
| Quy tắc | Tối đa 50 thành viên (V04); mã mời 8 ký tự, lời mời và mã hiệu lực 7 ngày (V05); `OWNER` không rời nhóm khi chưa chuyển quyền (`OWNER_CANNOT_LEAVE`), không tự xóa mình (`CANNOT_REMOVE_SELF`) |
| Tên thành viên | Gọi auth `/internal/users/batch` bằng token `client_credentials`, có timeout và cache ngắn |
| Outbox | `team.member-invited`, `team.member-joined`, `team.member-removed` |
| Nội bộ | `/internal/teams/{id}/members`, `/members/{userId}`, `/meeting-defaults` |

### Người D: desktop

| Việc | Đầu ra |
|---|---|
| Vỏ Electron | electron-vite, cấu trúc thư mục theo desktop.md, `webPreferences`, CSP, chặn điều hướng, quyền thiết bị, fuses |
| IPC | `src/shared/ipc.ts` với các kênh `auth:*`; kiểm tham số bằng Zod; preload công bố `window.meetmate` |
| Phiên đăng nhập | `TokenStore` với `safeStorage`, `AuthManager` có khóa refresh, sự kiện `auth:token-refreshed`, `auth:session-ended` |
| Renderer | React Router, layout, TanStack Query, api client theo mục 17 COMMON-ARCHITECTURE và desktop.md, bảng lỗi theo `code`, `useAction` |
| Màn hình | SCR-01 đăng nhập, SCR-02 đăng ký và OTP, SCR-03 quên mật khẩu, SCR-04 hồ sơ, SCR-05 danh sách nhóm và lời mời, SCR-06 chi tiết nhóm |
| Hồ sơ dev | Biến `MEETMATE_PROFILE` để chạy hai tài khoản trên một máy |
| Kiểm | Vitest cho adapter, schema IPC, khóa refresh; checklist bảo mật trong desktop.md phần áp dụng được |

Tray, thông báo Windows, deep link và updater ở giai đoạn 5.

## Thứ tự và mốc

```mermaid
flowchart LR
    A1[A: khung repo, compose hạ tầng, realm, topic] --> M1{{M1: khung chạy}}
    B1[B: nền auth, Keycloak client] --> M1
    C1[C: nền team] --> M1
    D1[D: vỏ Electron, IPC, api client] --> M1
    M1 --> B2[B: đăng ký, đăng nhập, hồ sơ]
    M1 --> D2[D: SCR-01 đến SCR-04]
    B2 --> M2{{M2: đăng nhập trên desktop}}
    D2 --> M2
    M1 --> A2[A: Gateway đủ route, notification tối thiểu]
    M2 --> C2[C: nhóm, lời mời, thành viên]
    M2 --> D3[D: SCR-05, SCR-06]
    A2 --> M3{{M3: nhóm trên desktop}}
    C2 --> M3
    D3 --> M3
    M3 --> M4{{M4: kiểm chứng giai đoạn 1}}
```

| Mốc | Xong khi | Ngày |
|---|---|---|
| M1. Khung chạy | `docker compose up` lên hạ tầng và các service rỗng; Gateway trả `UP`; desktop mở cửa sổ SCR-01; mỗi service đọc được token của user demo | Chưa gán |
| M2. Đăng nhập | Bước 2 đến 4 của kịch bản chạy qua Gateway | Chưa gán |
| M3. Nhóm | Bước 5 đến 8 chạy qua Gateway | Chưa gán |
| M4. Kiểm chứng | Cả kịch bản và bảng kiểm chứng dưới đạt trên máy sạch | Chưa gán |

Trước M1, người B, C, D không phải chờ người A:

- B và C chạy service bằng IDE với `docker-compose.local.yml` bản tạm (chỉ MySQL của mình và Keycloak dùng realm tạm).
- D dựng màn hình với mock server sinh từ OpenAPI, ví dụ `npx @stoplight/prism-cli mock docs/api/auth-service-openapi.yaml`. Mock chỉ để làm giao diện; M2 phải chạy với service thật.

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
| Khung repo, compose, `.env.sample` | A | Có | Chưa | Dựng sẵn cả 6 service Java và ai-service (xem docs/architecture/service-skeleton.md) |
| `init-topics.sh` | A | Có | Chưa | |
| Realm Keycloak, seed | A | Có | Chưa | |
| api-gateway | A | Có | Chưa | Route và quyền theo tiền tố path |
| notification-service tối thiểu | A | Chưa | Chưa | |
| auth-service: đăng ký, OTP | B | Chưa | Chưa | |
| auth-service: đăng nhập, refresh, đăng xuất | B | Chưa | Chưa | |
| auth-service: hồ sơ, ảnh, đổi mật khẩu | B | Chưa | Chưa | |
| auth-service: quên mật khẩu | B | Chưa | Chưa | |
| auth-service: `/internal/users/batch` | B | Chưa | Chưa | |
| auth-service: admin | B | Chưa | Chưa | Nếu kịp |
| team-service: nhóm, cài đặt mặc định | C | Chưa | Chưa | |
| team-service: lời mời, mã mời | C | Chưa | Chưa | |
| team-service: thành viên, chuyển quyền, rời nhóm | C | Chưa | Chưa | |
| team-service: `/internal/teams/**` | C | Chưa | Chưa | |
| desktop: vỏ Electron, IPC, phiên đăng nhập | D | Chưa | Chưa | |
| desktop: SCR-01 đến SCR-04 | D | Chưa | Chưa | |
| desktop: SCR-05, SCR-06 | D | Chưa | Chưa | |

## Câu hỏi cần nhóm chốt

| Câu hỏi | Vì sao cần | Đề xuất |
|---|---|---|
| Ai làm phần A, B, C, D | Bảng đối chiếu và mốc cần tên người | Người quen Docker và Spring Cloud làm A; người làm desktop nên là người sẽ làm focus engine ở giai đoạn 4 |
| Ngày cho từng mốc | Mốc chưa có ngày thì khó biết trễ | Nhóm tự ước lượng sau khi xem bảng chia việc |
| Làm thẳng trên `main` hay qua pull request | Mục 23.4 COMMON-ARCHITECTURE để chủ repo chốt, ghi vào `WORKFLOW.md` | Bốn người cùng sửa, nên dùng nhánh và pull request; ít nhất một người khác xem trước khi merge |
| Giữ test tự động ở mức nào | Mục 23.3 COMMON-ARCHITECTURE để dự án quyết định | Unit test cho `ServiceImpl` và `SecurityConfig` của mỗi service, Vitest cho phần desktop đã ghi ở trên |

Các câu trả lời cần ghi vào decision log từ C17.
