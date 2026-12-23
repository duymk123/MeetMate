# Hợp đồng REST API MeetMate

Mỗi service một file OpenAPI 3.0.3. File này ghi quy ước chung, bảng route ở Gateway và mục lục endpoint. Đặc tả nghiệp vụ của từng endpoint nằm ở [docs/use-cases](../use-cases/README.md); mỗi operation trong OpenAPI có trường `x-use-cases` trỏ về use case tương ứng.

| Phiên bản | Ngày | Trạng thái |
|---|---|---|
| 0.1 | 2026-12-13 | Bản nháp, theo đặc tả use case 0.2 và decision log C01 đến C15 (C16 chỉ đổi máy chạy STT, không đổi API) |
| 0.2 | 2026-12-23 | meeting-service thêm `callMode` và `POST /meetings/{meetingId}/call-token` (C18) |

## Danh sách file

| Service | File | Cổng dev | Tiền tố công khai |
|---|---|---|---|
| auth-service | [auth-service-openapi.yaml](auth-service-openapi.yaml) | 8081 | `/api/v1/auth`, `/api/v1/me`, `/api/v1/admin/users` |
| team-service | [team-service-openapi.yaml](team-service-openapi.yaml) | 8082 | `/api/v1/teams`, `/api/v1/team-invitations`, `/api/v1/admin/teams` |
| meeting-service | [meeting-service-openapi.yaml](meeting-service-openapi.yaml) | 8083 | `/api/v1/meetings`, `/api/v1/admin/meetings` |
| task-service | [task-service-openapi.yaml](task-service-openapi.yaml) | 8084 | `/api/v1/tasks`, `/api/v1/admin/tasks` |
| focus-service | [focus-service-openapi.yaml](focus-service-openapi.yaml) | 8085 | `/api/v1/focus`, `/api/v1/admin/focus` |
| notification-service | [notification-service-openapi.yaml](notification-service-openapi.yaml) | 8086 | `/api/v1/notifications`, `/ws/realtime` |
| ai-service | [ai-service-openapi.yaml](ai-service-openapi.yaml) | 8087 | `/api/v1/transcripts`, `/api/v1/recordings`, `/api/v1/ai`, `/api/v1/admin/ai`, `/ws/audio` |

API Gateway không có file riêng: Gateway chỉ route và kiểm JWT theo bảng ở mục "Route ở Gateway".

## Quy ước chung

Theo mục 14 COMMON-ARCHITECTURE, cụ thể cho MeetMate:

| Mục | Quy ước |
|---|---|
| Server | Desktop gọi Gateway `http://localhost:8080`. Mỗi file có thêm server trực tiếp của service, chỉ dùng khi dev và cho `/internal/**` |
| Xác thực người dùng | `Authorization: Bearer <access token>` (scheme `userJwt`). Endpoint không cần đăng nhập ghi `security: []` |
| Xác thực service | Token `client_credentials` của service gọi (scheme `serviceJwt`), role `SVC_<TÊN>`. Mỗi endpoint `/internal/**` ghi service nào được gọi trong `x-allowed-callers` |
| Quyền theo nghiệp vụ | Ghi trong `description` của operation, dòng "Quyền:". Service tự kiểm, Gateway chỉ kiểm có đăng nhập và role `ADMIN` cho `/api/v1/admin/**` |
| ID | UUID dạng chuỗi. `userId` là `sub` của Keycloak |
| Thời gian | ISO-8601 UTC (`format: date-time`). Mốc trong cuộc họp tính bằng mili giây từ `startedAt` (`*Ms`) |
| Khóa lạc quan | Tài nguyên sửa được có trường `version` (số nguyên). Request sửa gửi lại `version` đã đọc; sai thì `409 CONCURRENT_UPDATE` |
| Idempotency | `POST` tạo cuộc họp, tạo công việc, nhập cuộc họp, tạo nhóm nhận header `Idempotency-Key` (UUID). Cùng key cùng nội dung trả lại kết quả cũ (200); cùng key khác nội dung trả `409 IDEMPOTENCY_KEY_REUSED` |
| Phân trang | `?page=0&size=20&sort=createdAt,desc`; `size` tối đa 100, danh sách cuộc họp tối đa 50. Trả `{content, page{size, number, totalElements, totalPages}}`. Riêng phiên âm phân trang theo mốc thời gian: `?fromMs=0&limit=200`, `limit` tối đa 500 |
| Chuyển trạng thái | `POST` sub-resource: `/meetings/{id}/start`, `/tasks/{id}/complete` |
| Lỗi | `{code, message, timestamp, path}` cộng trường phụ theo `code` (`fieldErrors`, `remainingAttempts`, `retryAfterSeconds`...). Mã lỗi của từng operation ghi trong mô tả response |
| Không trả `NOT_FOUND` hay `FORBIDDEN` lộ thông tin | Tài nguyên thuộc nhóm hoặc cuộc họp người dùng không có quyền xem trả `404 NOT_FOUND` |

## Route ở Gateway

Thay cho bảng ở mục 7.1 SYSTEM-OVERVIEW. Route cụ thể đặt trước route chung.

| Path | Service | Ghi chú |
|---|---|---|
| `/api/v1/auth/**` | auth | Đăng ký, đăng nhập, refresh, đăng xuất, quên mật khẩu: `permitAll` |
| `/api/v1/me`, `/api/v1/me/**` | auth | Hồ sơ của tôi |
| `/api/v1/admin/users`, `/api/v1/admin/users/**` | auth | `ADMIN` |
| `/api/v1/teams/**`, `/api/v1/team-invitations/**` | team | |
| `/api/v1/admin/teams/**` | team | `ADMIN` |
| `/api/v1/meetings/**` | meeting | Gồm biên bản `/meetings/{id}/minutes/**` |
| `/api/v1/admin/meetings/**` | meeting | `ADMIN` |
| `/api/v1/transcripts/**`, `/api/v1/recordings/**`, `/api/v1/ai/**` | ai | `/recordings/uploads/**`, `/transcripts/{meetingId}/questions`, `/transcripts/{meetingId}/segments/{segmentId}/audio` và `/admin/ai/settings/test` đi route riêng timeout 120 giây; route khác 10 giây |
| `/api/v1/admin/ai/**` | ai | `ADMIN` |
| `/api/v1/tasks/**` | task | |
| `/api/v1/admin/tasks/**` | task | `ADMIN` |
| `/api/v1/focus/**` | focus | |
| `/api/v1/admin/focus/**` | focus | `ADMIN` |
| `/api/v1/notifications/**` | notification | |
| `/ws/audio` | ai | WebSocket nhị phân, handshake `permitAll`, JWT trong frame đầu |
| `/ws/realtime` | notification | STOMP, handshake `permitAll`, JWT trong frame `CONNECT` |
| `/internal/**` | Không route | `denyAll` |

Bảng trên là route tới service. Quyền ở `SecurityConfig` của api-gateway liệt kê đúng từng method và path công khai trong các file OpenAPI; method hoặc path khác bị chặn (403, hoặc 401 khi chưa đăng nhập). Thêm endpoint thì sửa OpenAPI và `SecurityConfig`; ngoài các tiền tố trên thì sửa thêm bảng này và `application.yml`. Test `GatewayRouteSecurityTest` đọc các file OpenAPI để đối chiếu.

CORS chỉ bật ở Gateway. Header request được phép: `Authorization`, `Content-Type`, `Idempotency-Key`, `If-None-Match`, `Accept`, `X-Client-Version`. Header response cho renderer đọc: `X-Request-Id`, `WWW-Authenticate`, `Content-Disposition`, `ETag`, `Date`. Thêm header vào OpenAPI thì thêm vào danh sách này.

Origin mặc định: dev server Vite (`http://localhost:5173`, `http://127.0.0.1:5173`) và `file://` của bản desktop đóng gói. Đo với Electron 45.7.0, trang `file://` không gửi `Origin` khi gọi REST và gửi `Origin: file://` khi mở WebSocket. Không cho `null`. `/ws/realtime` được kiểm Origin lần nữa ở notification-service (`REALTIME_ALLOWED_ORIGINS`), nên đổi danh sách thì đổi cả hai nơi.

## REST nội bộ

Bổ sung cho bảng 7.2 SYSTEM-OVERVIEW. Các dòng có dấu (mới) phát sinh khi viết OpenAPI.

| Bên gọi | Endpoint | Mục đích |
|---|---|---|
| team | `POST /internal/users/batch` (auth) | Lấy tên hiển thị khi trả danh sách thành viên |
| team | `GET /internal/llm-modes` (ai) (mới) | Kiểm chế độ LLM admin đã bật khi trưởng nhóm lưu cài đặt |
| team | `GET /internal/app-catalog/items` (focus) (mới) | Kiểm mục ngoại lệ ứng dụng có trong danh mục |
| meeting | `GET /internal/teams/{teamId}/members/{userId}`, `GET /internal/teams/{teamId}/members`, `GET /internal/teams/{teamId}/meeting-defaults` (team) | Kiểm thành viên, lấy giá trị để chụp vào cuộc họp |
| meeting | `GET /internal/audio-retention` (ai) | Đọc số ngày lưu audio cho điều khoản khi còn SCHEDULED, chốt lúc bắt đầu |
| meeting | `GET /internal/recordings/{recordingId}` (ai) | Kiểm file nhập đã sẵn sàng |
| meeting | `POST /internal/meetings/{meetingId}/reprocess` (ai) | Tạo lại tóm tắt |
| ai | `GET /internal/tasks?meetingId=` (task) | Tiêu đề và trạng thái của các việc đã xử lý để tránh gợi ý trùng khi trích xuất lại (UC-SUM-04 A1) |
| meeting | `GET /internal/tasks` (task) (mới) | Lấy bảng công việc khi xuất biên bản |
| task | `GET /internal/teams/{teamId}/members/{userId}` (team) | Kiểm người phụ trách |
| task | `GET /internal/teams/{teamId}/meeting-defaults` (team) (mới) | Lấy `teamName` để chụp vào `tasks.team_name` |
| task | `POST /internal/users/batch` (auth) (mới) | Lấy tên người phụ trách, người tạo cho `PersonRef` (database/task README, mục "Ánh xạ") |
| ai | `GET /internal/teams/{teamId}/members/{userId}` (team) (mới) | Kiểm người mở phiên tải file ghi âm là thành viên nhóm |
| task | `GET /internal/meetings/{meetingId}` (meeting) | Kiểm chủ trì khi xem việc gợi ý; kiểm cuộc họp cùng nhóm và chụp tiêu đề, giờ bắt đầu, chủ trì khi tạo việc tay |
| focus | `GET /internal/meetings/{meetingId}/participants/{userId}` (meeting) | Kiểm khi mở phiên giám sát |
| ai | `GET /internal/meetings/{meetingId}/participants/{userId}`, `GET /internal/meetings/{meetingId}` (meeting) | Kiểm luồng audio, quyền xem phiên âm, dựng prompt |
| ai | `GET /internal/meetings/viewable` (meeting) (mới) | Danh sách cuộc họp người dùng được xem, cho tìm kiếm trên cả nhóm |
| notification | `GET /internal/meetings/{meetingId}/participants/{userId}` (meeting) | Kiểm quyền `SUBSCRIBE` |
| notification | `POST /internal/users/batch` (auth), `GET /internal/teams/{teamId}/members` (team) | Lấy email và danh sách người nhận |

## Thay đổi so với SYSTEM-OVERVIEW

Khi viết OpenAPI, nhóm thêm hoặc đổi các điểm sau. SYSTEM-OVERVIEW và đặc tả đã được sửa theo.

| Điểm | Nội dung |
|---|---|
| Biên bản | Nằm dưới `/api/v1/meetings/{meetingId}/minutes`, không có tiền tố `/api/v1/minutes` riêng |
| Topic `meeting.paused`, `meeting.resumed` | meeting-service phát khi chủ trì tạm dừng, tiếp tục. ai-service dùng mốc để bỏ khung audio, notification-service đẩy trạng thái |
| Thống kê admin | Mỗi service một endpoint `/api/v1/admin/<tài nguyên>/stats`, vì Gateway không gộp được một path cho nhiều service |
| Heartbeat | `POST /meetings/{meetingId}/heartbeat` mỗi 30 giây, để meeting-service biết ai mất kết nối quá 2 phút (UC-MEET-05 A4) |
| Nhắc tự kết thúc | Không có sự kiện riêng. Desktop chủ trì tự nhắc 10 phút trước `autoEndAt` (UC-MEET-09 A1) |

## Mục lục endpoint

Bảng gọn theo mẫu `Method | Path | Quyền | Use case`. Chi tiết request, response, mã lỗi ở file OpenAPI.

### auth-service

| Method | Path | Quyền | Use case |
|---|---|---|---|
| POST | `/api/v1/auth/register/otp` | Khách | UC-AUTH-01 |
| POST | `/api/v1/auth/register/verify` | Khách | UC-AUTH-01 |
| POST | `/api/v1/auth/register` | Khách | UC-AUTH-01 |
| POST | `/api/v1/auth/desktop/login` | Khách | UC-AUTH-02 |
| POST | `/api/v1/auth/desktop/refresh` | Khách (có refresh token) | UC-AUTH-02 |
| POST | `/api/v1/auth/desktop/logout` | Khách (có refresh token) | UC-AUTH-03 |
| POST | `/api/v1/auth/password/forgot` | Khách | UC-AUTH-04 |
| POST | `/api/v1/auth/password/verify` | Khách | UC-AUTH-04 |
| POST | `/api/v1/auth/password/reset` | Khách | UC-AUTH-04 |
| GET, PATCH | `/api/v1/me` | Người dùng | UC-AUTH-05 |
| PUT | `/api/v1/me/avatar` | Người dùng | UC-AUTH-05 |
| POST | `/api/v1/me/password` | Người dùng | UC-AUTH-05 |
| GET | `/api/v1/admin/users` | Admin | UC-ADM-01 |
| GET | `/api/v1/admin/users/{userId}` | Admin | UC-ADM-01 |
| POST | `/api/v1/admin/users/{userId}/disable`, `/enable` | Admin | UC-ADM-01 |
| GET | `/api/v1/admin/users/stats` | Admin | UC-ADM-05 |

### team-service

| Method | Path | Quyền | Use case |
|---|---|---|---|
| GET, POST | `/api/v1/teams` | Người dùng | UC-TEAM-01 |
| GET, PATCH | `/api/v1/teams/{teamId}` | Thành viên; sửa: OWNER, DEPUTY | UC-TEAM-01 |
| GET | `/api/v1/teams/{teamId}/members` | Thành viên | UC-TEAM-04 |
| DELETE | `/api/v1/teams/{teamId}/members/{userId}` | OWNER, DEPUTY | UC-TEAM-04 |
| PUT | `/api/v1/teams/{teamId}/members/{userId}/role` | OWNER | UC-TEAM-04 |
| POST | `/api/v1/teams/{teamId}/ownership-transfer` | OWNER | UC-TEAM-04 |
| POST | `/api/v1/teams/{teamId}/leave` | Thành viên, trừ OWNER | UC-TEAM-05 |
| GET, POST | `/api/v1/teams/{teamId}/invitations` | OWNER, DEPUTY | UC-TEAM-02 |
| POST | `/api/v1/teams/{teamId}/invitations/{invitationId}/revoke`, `/resend` | OWNER, DEPUTY | UC-TEAM-02 |
| POST, DELETE | `/api/v1/teams/{teamId}/invite-code` | OWNER, DEPUTY | UC-TEAM-02 |
| POST | `/api/v1/teams/join` | Người dùng | UC-TEAM-03 |
| GET | `/api/v1/team-invitations/me` | Người dùng | UC-TEAM-03 |
| POST | `/api/v1/team-invitations/{invitationId}/accept`, `/decline` | Người được mời | UC-TEAM-03 |
| GET, PUT | `/api/v1/teams/{teamId}/focus-policy` | Xem: thành viên; sửa: OWNER, DEPUTY | UC-TEAM-06 |
| GET, PUT | `/api/v1/teams/{teamId}/settings` | Xem: thành viên; sửa: OWNER, DEPUTY | UC-TEAM-07 |
| GET | `/api/v1/admin/teams/stats` | Admin | UC-ADM-05 |

### meeting-service

| Method | Path | Quyền | Use case |
|---|---|---|---|
| POST | `/api/v1/meetings` | Thành viên nhóm | UC-MEET-01 |
| GET | `/api/v1/meetings` | Thành viên nhóm | UC-MEET-03 |
| GET | `/api/v1/meetings/me` | Người dùng | UC-MEET-03 |
| POST | `/api/v1/meetings/imports` | Thành viên nhóm | UC-MEET-10 |
| GET, PATCH | `/api/v1/meetings/{meetingId}` | Xem: người được mời; sửa: chủ trì | UC-MEET-02, UC-MEET-03 |
| POST | `/api/v1/meetings/{meetingId}/cancel` | Chủ trì | UC-MEET-02 |
| GET | `/api/v1/meetings/{meetingId}/terms` | Người được mời | UC-MEET-04 |
| POST | `/api/v1/meetings/{meetingId}/consent` | Người được mời | UC-MEET-04 |
| POST | `/api/v1/meetings/{meetingId}/join`, `/leave`, `/heartbeat` | Người được mời | UC-MEET-05 |
| POST | `/api/v1/meetings/{meetingId}/call-token` | Người đang trong phòng, cuộc họp `IN_APP` | UC-MEET-05 |
| POST | `/api/v1/meetings/{meetingId}/start`, `/pause`, `/resume`, `/end` | Chủ trì | UC-MEET-06, 07, 09 |
| GET | `/api/v1/meetings/{meetingId}/participants` | Người được mời | UC-MEET-05 |
| GET, POST | `/api/v1/meetings/{meetingId}/bookmarks` | Người được mời | UC-MEET-08 |
| DELETE | `/api/v1/meetings/{meetingId}/bookmarks/{bookmarkId}` | Người tạo | UC-MEET-08 |
| GET, PUT | `/api/v1/meetings/{meetingId}/minutes` | Xem theo V10; sửa: chủ trì | UC-SUM-02, UC-SUM-03 |
| GET | `/api/v1/meetings/{meetingId}/minutes/versions`, `/versions/{versionNumber}` | Người được mời | UC-SUM-02 |
| POST | `/api/v1/meetings/{meetingId}/minutes/publish`, `/reopen`, `/regenerate` | Chủ trì | UC-SUM-03 đến 05 |
| GET | `/api/v1/meetings/{meetingId}/minutes/export` | Theo V10 | UC-SUM-06 |
| GET | `/api/v1/admin/meetings/stats` | Admin | UC-ADM-05 |

### ai-service

| Method | Path | Quyền | Use case |
|---|---|---|---|
| WS | `/ws/audio` | Người tham gia | UC-TRANS-01 |
| GET | `/api/v1/transcripts/{meetingId}/segments` | Người được mời | UC-TRANS-02 |
| PATCH | `/api/v1/transcripts/{meetingId}/segments/{segmentId}` | Chủ trì | UC-TRANS-04 |
| GET | `/api/v1/transcripts/{meetingId}/segments/{segmentId}/audio` | Người được mời | UC-TRANS-02 |
| GET | `/api/v1/transcripts/{meetingId}/search` | Người được mời | UC-TRANS-03 |
| GET | `/api/v1/transcripts/search` | Thành viên nhóm | UC-TRANS-03 |
| GET | `/api/v1/transcripts/{meetingId}/speakers` | Người được mời | UC-TRANS-04 |
| PUT | `/api/v1/transcripts/{meetingId}/speakers/{label}` | Chủ trì | UC-TRANS-04 |
| GET | `/api/v1/transcripts/{meetingId}/processing` | Người được mời | UC-SUM-02 |
| POST | `/api/v1/transcripts/{meetingId}/questions` | Người được mời | UC-SUM-07 |
| POST | `/api/v1/recordings/uploads` | Thành viên nhóm | UC-MEET-10 |
| GET | `/api/v1/recordings/uploads/{uploadId}` | Người tải | UC-MEET-10 |
| PUT | `/api/v1/recordings/uploads/{uploadId}/parts/{partNumber}` | Người tải | UC-MEET-10 |
| POST | `/api/v1/recordings/uploads/{uploadId}/complete` | Người tải | UC-MEET-10 |
| GET | `/api/v1/ai/llm-modes` | Người dùng | UC-TEAM-07 |
| GET, PUT | `/api/v1/admin/ai/settings` | Admin | UC-ADM-02, UC-ADM-04 |
| POST | `/api/v1/admin/ai/settings/test` | Admin | UC-ADM-02 |
| GET | `/api/v1/admin/ai/stats` | Admin | UC-ADM-05 |

### task-service

| Method | Path | Quyền | Use case |
|---|---|---|---|
| GET, POST | `/api/v1/tasks` | Thành viên nhóm | UC-TASK-03, UC-TASK-06 |
| GET | `/api/v1/tasks/me` | Người dùng | UC-TASK-06 |
| GET | `/api/v1/tasks/suggestions` | Chủ trì nguồn, OWNER, DEPUTY, SECRETARY | UC-TASK-02 |
| POST | `/api/v1/tasks/suggestions/review` | Chủ trì nguồn, OWNER, DEPUTY, SECRETARY | UC-TASK-02 |
| GET, PATCH | `/api/v1/tasks/{taskId}` | Xem: thành viên; sửa: BR-TASK-02 | UC-TASK-04, UC-TASK-08 |
| GET | `/api/v1/tasks/{taskId}/history` | Thành viên | UC-TASK-06 |
| POST | `/api/v1/tasks/{taskId}/start`, `/complete`, `/reopen` | BR-TASK-03 | UC-TASK-05 |
| POST | `/api/v1/tasks/{taskId}/cancel` | BR-TASK-04 | UC-TASK-05 |
| POST | `/api/v1/tasks/{taskId}/notes` | Người phụ trách | UC-TASK-05 |
| GET | `/api/v1/admin/tasks/stats` | Admin | UC-ADM-05 |

### focus-service

| Method | Path | Quyền | Use case |
|---|---|---|---|
| POST | `/api/v1/focus/sessions` | Người tham gia | UC-FOCUS-02 |
| PATCH | `/api/v1/focus/sessions/{sessionId}` | Chủ phiên | UC-FOCUS-02 |
| POST | `/api/v1/focus/sessions/{sessionId}/pause`, `/resume`, `/close` | Chủ phiên | UC-FOCUS-02 |
| POST | `/api/v1/focus/sessions/{sessionId}/warnings` | Chủ phiên | UC-FOCUS-04 |
| PATCH | `/api/v1/focus/warnings/{warningId}` | Chủ cảnh báo | UC-FOCUS-04 |
| GET | `/api/v1/focus/app-catalog` | Người dùng | UC-FOCUS-02 |
| GET | `/api/v1/focus/meetings/{meetingId}/live-status` | Chủ trì | UC-FOCUS-04 |
| GET | `/api/v1/focus/meetings/{meetingId}/report` | Chủ trì | UC-FOCUS-05 |
| GET | `/api/v1/focus/meetings/{meetingId}/report/participants/{userId}` | Chủ trì | UC-FOCUS-05 |
| GET | `/api/v1/focus/me/meetings`, `/me/meetings/{meetingId}` | Người tham gia | UC-FOCUS-06 |
| POST | `/api/v1/focus/warnings/{warningId}/acknowledge` | Chủ cảnh báo | UC-FOCUS-06 |
| POST | `/api/v1/focus/warnings/{warningId}/disputes` | Chủ cảnh báo | UC-FOCUS-07 |
| POST | `/api/v1/focus/warnings/{warningId}/dispute-resolution` | Chủ trì | UC-FOCUS-08 |
| GET, PUT | `/api/v1/admin/focus/settings` | Admin | UC-ADM-03, UC-ADM-04 |
| GET, POST | `/api/v1/admin/focus/app-catalog/items` | Admin | UC-ADM-03 |
| PUT, DELETE | `/api/v1/admin/focus/app-catalog/items/{itemKey}` | Admin | UC-ADM-03 |

### notification-service

| Method | Path | Quyền | Use case |
|---|---|---|---|
| GET | `/api/v1/notifications` | Người dùng | UC-NOTI-01 |
| GET | `/api/v1/notifications/unread-count` | Người dùng | UC-NOTI-01 |
| POST | `/api/v1/notifications/{notificationId}/read` | Người nhận | UC-NOTI-01 |
| POST | `/api/v1/notifications/read-all` | Người dùng | UC-NOTI-01 |
| GET, PUT | `/api/v1/notifications/preferences` | Người dùng | UC-NOTI-03 |
| STOMP | `/ws/realtime` | Người dùng | UC-NOTI-01, UC-TRANS-01, UC-FOCUS-04 |

## Kiểm tra

Chạy từ gốc repo để lint cả 7 file (cần Node.js, `npx` tự tải Redocly CLI):

```powershell
npx @redocly/cli lint docs/api/*-openapi.yaml
```
