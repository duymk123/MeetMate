# Tiến độ auth-service

| Mục | Nội dung |
|---|---|
| Người phụ trách | Minh |
| Nhánh | `dev/minh` |
| Tài liệu | [01-auth.md](../docs/use-cases/01-auth.md), [09-admin.md](../docs/use-cases/09-admin.md), [auth-service-openapi.yaml](../docs/api/auth-service-openapi.yaml), [docs/database/auth](../docs/database/auth), [docs/kafka/events.md](../docs/kafka/events.md), [service-skeleton.md](../docs/architecture/service-skeleton.md) |

File này ghi phần code đã làm của service. Link PR, kết quả review và ngày merge vẫn ghi ở file chia việc trên Google Sheet. Cách cập nhật file này ở mục "Cập nhật file tiến độ" của [WORKFLOW.md](../WORKFLOW.md).

Trạng thái dùng chung: `Chưa bắt đầu`, `Đang làm`, `Cần sửa`, `Chờ review`, `Đã merge`, `Tạm hoãn`.

## Việc nền

Việc nền không có dòng riêng trên file chia việc. Người phụ trách theo dõi ở đây.

| Mã | Giai đoạn | Việc | Ưu tiên | Trạng thái |
|---|---|---|---|---|
| NEN-AUTH-01 | 1 | API nội bộ users/batch | M | Đã merge |

### NEN-AUTH-01 API nội bộ users/batch

`POST /internal/users/batch` trả tên hiển thị, email theo danh sách userId. team-service và notification-service gọi. Cần bảng `user_profiles` của UC-AUTH-01 trước.

- [x] Endpoint trả mảng `UserSummary` theo auth-service-openapi.yaml, nhận 1 đến 200 userId mỗi lần
- [x] Chỉ nhận token `client_credentials` của team-service, notification-service; service khác bị 403
- [x] userId không tồn tại thì bỏ qua, không trả lỗi cả lô
- [x] Test controller cho trường hợp đúng, danh sách rỗng hoặc quá 200 phần tử, bên gọi sai

Xong khi `.\mvnw.cmd -pl auth-service verify` qua và team-service gọi được (hoặc từ mock).

## Use case

Mã việc lấy theo file chia việc. Cột "Cần nền" là việc nền phải xong trước khi ghép thật.

| Mã việc | Use case | Tên | Giai đoạn | Trạng thái | Cần nền |
|---|---|---|---|---|---|
| MINH-01 | UC-AUTH-01 | Đăng ký tài khoản bằng email và OTP | 1 | Đã merge | NEN-INFRA-01 (hạ tầng) |
| MINH-02 | UC-AUTH-02 | Đăng nhập | 1 | Đã merge | NEN-DESK-02 (desktop-app) |
| MINH-03 | UC-AUTH-03 | Đăng xuất | 1 | Đã merge | NEN-DESK-02 (desktop-app) |
| MINH-04 | UC-AUTH-04 | Quên và đặt lại mật khẩu | 1 | Đã merge | |
| MINH-05 | UC-AUTH-05 | Xem và cập nhật hồ sơ | 1 | Đã merge | NEN-INFRA-01 (MinIO) |
| MINH-29 | UC-ADM-01 | Quản lý người dùng | 5 | Đã merge | |
| MINH-30 | UC-ADM-05 | Xem thống kê sử dụng hệ thống | 5 | Đã merge | |

Chi tiết phần việc của từng dòng ở cột "Phần việc cần làm" của file chia việc.

## Nhật ký

Thêm dòng mới ở cuối bảng sau mỗi lần code.

| Ngày | Người | Mã | Đã làm |
|---|---|---|---|
| 2026-12-13 | Minh | | Tạo file tiến độ. Repo mới có khung service, chưa có entity nghiệp vụ |
| 2026-12-18 | Trường | MINH-02 | Trên `dev/truong`. `POST /auth/desktop/login`: email đổi chữ thường, password grant tới Keycloak bằng client `meetmate-auth-service`, thành công thì ghi `last_login_at`. Keycloak từ chối thì tra hồ sơ để chọn mã: không có hồ sơ hoặc sai mật khẩu 401 `INVALID_CREDENTIALS`, hồ sơ `DISABLED` 403 `ACCOUNT_DISABLED`, Keycloak báo đang khóa theo brute force thì 423 `ACCOUNT_TEMPORARILY_LOCKED` kèm `retryAfterSeconds` tính từ lần sai cuối (V03, `meetmate.auth.login-lock-seconds`). `POST /auth/desktop/refresh`: refresh grant; Keycloak từ chối thì gọi logout với chính token đó để kết thúc phiên (BR-AUTH-06) rồi trả 401 `INVALID_REFRESH_TOKEN`, hoặc 403 `ACCOUNT_DISABLED` khi Keycloak báo user bị tắt. Keycloak lỗi hoặc trả sai dạng thì 503 `IDENTITY_PROVIDER_UNAVAILABLE`. Response có token kèm `Cache-Control: no-store`. `GET /me` trả hồ sơ, `roles` theo JWT. Đã chạy `.\mvnw.cmd -pl auth-service clean verify` (21 test, 16 test mới; Keycloak giả bằng MockRestServiceServer và Mockito, H2 chế độ MySQL). Chưa chạy với Keycloak và MySQL thật (máy chưa chạy Docker) |
| 2026-12-18 | Trường | MINH-03 | Trên `dev/truong`. `POST /auth/desktop/logout`: gọi logout của Keycloak bằng client `meetmate-auth-service` với refresh token trong body, trả 204. Keycloak từ chối token (hết hạn, phiên đã kết thúc) vẫn 204; chỉ khi Keycloak không phản hồi hoặc lỗi 5xx mới trả 503 `IDENTITY_PROVIDER_UNAVAILABLE`. Đã chạy `.\mvnw.cmd -pl auth-service clean verify` (24 test, 3 test mới) |
| 2026-12-18 | Trường | MINH-01 | Trên `dev/truong`. `POST /auth/register/otp`: email đã có hồ sơ thì 409 `EMAIL_ALREADY_REGISTERED`; giới hạn V01 tính trên `otp_challenges` (gửi lại sau 60 giây, tối đa 5 lần mỗi giờ, 429 `OTP_RATE_LIMITED` kèm `retryAfterSeconds`); challenge cũ sang `SUPERSEDED`, challenge mới lưu `SHA-256(otp + id)`, commit rồi mới gửi email qua SMTP; SMTP lỗi thì xóa challenge (không tính vào giới hạn) và trả 503 `EMAIL_DELIVERY_FAILED`. `POST /auth/register/verify`: sai thì 400 `OTP_INVALID` kèm `remainingAttempts`, lần sai thứ 5 sang `LOCKED` và trả `OTP_ATTEMPTS_EXCEEDED`, quá hạn thì `EXPIRED` và `OTP_EXPIRED`; đúng thì `VERIFIED`, trả `verificationToken` 15 phút (chỉ lưu SHA-256). `POST /auth/register`: kiểm token (`VERIFICATION_EXPIRED`), V02 và mật khẩu không trùng email (`WEAK_PASSWORD`), tạo user Keycloak (`emailVerified`, mật khẩu, firstName là từ cuối của họ tên, lastName là phần còn lại), gán realm role `USER`, rồi trong một transaction đánh dấu `CONSUMED`, tạo `user_profiles` và ghi outbox `user.registered`; gán role hoặc ghi DB lỗi thì xóa user Keycloak vừa tạo. Xong thì password grant, trả 201 với cặp token. Tên hiển thị để trống thì lấy họ tên, cắt còn 50 ký tự. Job xóa OTP hết hạn quá một ngày. Đã chạy `.\mvnw.cmd -pl auth-service clean verify` (44 test, 20 test mới; Keycloak, SMTP giả). Chưa chạy với Keycloak, MySQL, Mailpit thật (máy chưa chạy Docker); chưa có consumer `user.registered` (NEN-NOTI-01) |
| 2026-12-18 | Trường | MINH-04 | Trên `dev/truong`. Dùng chung phần OTP của MINH-01 với mục đích `PASSWORD_RESET`. `POST /auth/password/forgot` luôn 202 (BR-AUTH-05): email nào cũng tạo challenge và áp cùng giới hạn gửi (429 `OTP_RATE_LIMITED`), chỉ tài khoản `ACTIVE` được gửi email (E4), email gửi sau khi trả response để thời gian phản hồi không lộ email có tài khoản; gửi lỗi thì bỏ challenge. `POST /auth/password/verify` như bước kiểm OTP đăng ký, email không có tài khoản cũng nhận `OTP_INVALID`. `POST /auth/password/reset`: kiểm `resetToken` (`VERIFICATION_EXPIRED`, kể cả token của bước đăng ký), V02 (`WEAK_PASSWORD`), đặt mật khẩu qua Keycloak admin API, thu hồi mọi phiên của user, gỡ khóa tạm do đăng nhập sai (V03) để đăng nhập được ngay bằng mật khẩu mới, rồi mới đánh dấu token `CONSUMED`; Keycloak lỗi thì 503, token dùng lại được. Đã chạy `.\mvnw.cmd -pl auth-service clean verify` (52 test, 8 test mới). Chưa chạy với Keycloak, Mailpit thật |
| 2026-12-18 | Trường | MINH-05 | Trên `dev/truong`. `PATCH /me` sửa họ tên, tên hiển thị kèm `version` (khác version thì 409 `CONCURRENT_UPDATE`). `PUT /me/avatar` nhận multipart trường `file`: kiểm png hoặc jpg theo chữ ký đầu file và tối đa 2 MiB (`INVALID_AVATAR`, kể cả khi vượt giới hạn multipart), ghi MinIO bucket `meetmate-avatars` khóa `users/{userId}/{uuid}.png|jpg`, cập nhật hồ sơ rồi mới xóa ảnh cũ; lỗi khi cập nhật thì xóa ảnh vừa ghi. Thêm `io.minio:minio` 8.5.17 vào pom của auth-service. `avatarUrl` là URL GET đã ký 24 giờ, ký theo `MINIO_PUBLIC_ENDPOINT` (địa chỉ desktop với tới, mặc định `http://localhost:9000`; thêm vào `.env.sample`, docker-compose). `POST /me/password` (A1): kiểm V02 (`WEAK_PASSWORD`), xác minh mật khẩu hiện tại bằng password grant (`INVALID_CREDENTIALS` 401) rồi kết thúc phiên vừa tạo, thu hồi mọi phiên Keycloak khác của user trừ phiên của token đang gọi (claim `sid`, thêm `sessionId` vào `Actor`; token không có `sid` thì thu hồi hết), rồi mới đặt mật khẩu mới. Đã chạy `.\mvnw.cmd -pl auth-service clean verify` (64 test, 12 test mới). Chưa chạy với Keycloak, MinIO thật. Máy demo chỉ mở MinIO ở `127.0.0.1:9000`, máy thành viên chưa xem được ảnh đại diện (chờ NEN-INFRA) |
| 2026-12-19 | Duy | NEN-AUTH-01 | Làm thay Minh trên `dev/duy`. `InternalUserController` `POST /internal/users/batch` nhận 1 đến 200 `userIds` (sai thì 400 `VALIDATION_ERROR`), đọc `user_profiles` bằng `WHERE id IN`, trả `UserSummary` gồm `fullName`, `avatarUrl` ký tạm, `status`; id không có thì bỏ qua, id trùng trả một dòng. Người bị khóa vẫn trả kèm `status` để bên gọi tự quyết. Luật SVC_TEAM, SVC_NOTIFICATION đã có trong `SecurityConfig`. Kiểm: `.\mvnw.cmd -pl auth-service verify` qua, 4 test mới trong `InternalUserApiTest` (đúng, trùng id, rỗng hoặc 201 phần tử, service sai và token người dùng 403, không token 401). Chưa gọi thử từ team-service thật |
| 2026-12-20 | Duy | NEN-AUTH-01 | PR #19 đã merge vào `main` |
| 2026-12-20 | Duy | DUY-19, DUY-20, DUY-21 | Cho task-service gọi `POST /internal/users/batch` để lấy tên người phụ trách, người tạo việc (database/task README, mục "Ánh xạ"). Thêm `task-service` vào `x-allowed-callers` trong OpenAPI, `meetmate-task-service: SVC_TASK` vào `internal-clients`, SVC_TASK vào luật `SecurityConfig`. Kiểm: `InternalUserApiTest` thêm trường hợp SVC_TASK; `.\mvnw.cmd -pl auth-service verify` qua. Cần báo Minh |
| 2026-12-21 | Duy | MINH-29 | Làm thay Minh. `AdminUserController`, `AdminUserServiceImpl`. `GET /admin/users`: `q` tìm một phần trong họ tên hoặc email không phân biệt hoa thường (ký tự `%`, `_` không là ký tự đại diện), lọc `status`, `sort` chỉ nhận `createdAt`, `fullName`, `email` (đọc giá trị gốc vì Spring tách `field,asc` theo dấu phẩy), mặc định mới tạo trước; `roles` mỗi dòng đọc `GET /users/{id}/role-mappings/realm` của Keycloak, chỉ giữ USER, ADMIN; Keycloak lỗi thì 503 (đã thêm vào OpenAPI). `GET /admin/users/{id}`: thêm `lastLoginAt` từ cột DB, `disabledBy`; không trả số nhóm đang tham gia (UC-ADM-01 A2) vì không có trong hợp đồng, người dùng đồng ý. `POST .../disable`: tự khóa 409 `CANNOT_DISABLE_SELF` (mã mới), gọi Keycloak `PUT /users/{id}` `enabled=false` rồi `logout` mọi phiên, ngoài transaction; xong mới cập nhật có điều kiện `status = 'ACTIVE'` và ghi `admin_audit_logs` `USER_DISABLED` `{"reason"}` trong một transaction; ghi DB lỗi thì bật lại ở Keycloak. Khóa người đã bị khóa vẫn tắt lại ở Keycloak, giữ lý do cũ, không thêm nhật ký. `POST .../enable` tương tự, xóa các cột `disabled_*`. Không tăng `version` hồ sơ. Kiểm: `AdminUserApiTest` 6 test, `KeycloakClientTest` thêm 2; `.\mvnw.cmd -pl auth-service verify` qua 77 test. Chưa chạy với Keycloak thật (quyền `view-realm`, `manage-users` của service account đã có trong realm) |
| 2026-12-21 | Duy | MINH-30 | Làm thay Minh. `GET /admin/users/stats?period=7d\|30d\|90d` (mặc định 30d): `totalUsers` mọi hồ sơ, `newUsers` hồ sơ tạo trong kỳ, `disabledUsers` số đang bị khóa lúc gọi; `period` sai 400 `VALIDATION_ERROR`, cách đếm ghi trong OpenAPI. `StatsPeriod` chép cách của task-service. Kiểm: `AdminUserApiTest.statsCountOnlyNumbers`, `onlyAdminsGetIn`. Phần gộp số liệu ở SCR-19 thuộc desktop |
| 2026-12-21 | Duy | MINH-29, MINH-30 | Mở PR #37 vào `main` |
| 2026-12-22 | Duy | NEN-INFRA-01 | Làm thay Minh. Seed `demo` thêm 4 thành viên nhóm. Kiểm: chạy migration và seed hai lần trên database trống, `verify` của service đạt |
| 2026-12-22 | Duy | MINH-01, MINH-04, MINH-29 | Keycloak 26.8 trả 401 cho token không có scope `kc-admin-api`, nên đăng ký, đặt lại mật khẩu, danh sách và khóa người dùng đều lỗi `IDENTITY_PROVIDER_UNAVAILABLE`. Sửa ở `infrastructure/keycloak`, code auth-service không đổi. Chạy thật trên desktop: đăng ký một tài khoản, admin khóa tài khoản đó, đăng nhập lại báo tài khoản bị khóa. Chưa thử lại đặt lại mật khẩu |
