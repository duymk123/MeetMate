# Tiến độ api-gateway

| Mục | Nội dung |
|---|---|
| Người phụ trách | Duy |
| Nhánh | `dev/duy` |
| Tài liệu | [docs/api/README.md](../docs/api/README.md) (bảng route), mục 12 [COMMON-ARCHITECTURE.md](../COMMON-ARCHITECTURE.md) |

File này ghi phần code đã làm của service. Link PR, kết quả review và ngày merge vẫn ghi ở file chia việc trên Google Sheet. Cách cập nhật file này ở mục "Cập nhật file tiến độ" của [WORKFLOW.md](../WORKFLOW.md).

Trạng thái dùng chung: `Chưa bắt đầu`, `Đang làm`, `Cần sửa`, `Chờ review`, `Đã merge`, `Tạm hoãn`.

## Việc nền

Việc nền không có dòng riêng trên file chia việc. Người phụ trách theo dõi ở đây.

| Mã | Giai đoạn | Việc | Ưu tiên | Trạng thái |
|---|---|---|---|---|
| NEN-GW-01 | 1 | Nhận và đối chiếu Gateway | M | Đã merge |
| NEN-GW-02 | 1 | Chạy thử Gateway ở mốc M1 | M | Đang làm |
| NEN-GW-03 | 2 đến 5 | Giữ route Gateway trong cả dự án | M | Đang làm |
| NEN-GW-04 | 5 | Hoàn thiện Gateway | S | Đã merge |

### NEN-GW-01 Nhận và đối chiếu Gateway

Đọc khung Gateway (`SecurityConfig`, `BusinessRoleConverter`, route trong `application.yml`), đối chiếu route và quyền với bảng ở docs/api/README.md, sửa chỗ lệch.

- [x] Route theo bảng ở docs/api/README.md, gồm route timeout dài cho upload và LLM
- [x] `ADMIN` cho `/api/v1/admin/**`, `denyAll` cho `/internal/**` và path lạ
- [x] CORS cho `http://localhost:5173`, header theo OpenAPI (`If-None-Match`, `ETag`)
- [x] `GatewayRouteSecurityTest` và `BusinessRoleConverterTest` kiểm bảng route và quyền

Xong khi `.\mvnw.cmd -pl api-gateway verify` qua. Đã merge ngày 2026-12-13 (commit `f4fd52f`).

### NEN-GW-02 Chạy thử Gateway ở mốc M1

Làm cùng Minh (NEN-INFRA-01 ở [infrastructure/TIEN-DO.md](../infrastructure/TIEN-DO.md)).

- [ ] `docker compose up -d --build`, `GET /actuator/health` của Gateway trả `UP`
- [x] Lấy token user demo từ Keycloak, gọi một route `/api/v1/**` qua Gateway: Gateway nhận token
- [x] Gọi `/internal/**` qua Gateway bị chặn
- [x] Gọi `/api/v1/admin/**` bằng tài khoản `USER` bị 403

Xong khi cả bốn mục trên chạy được trên Docker, ghi kết quả vào bảng đối chiếu ở [docs/plans/phase-1.md](../docs/plans/phase-1.md).

### NEN-GW-03 Giữ route Gateway trong cả dự án

Cả nhóm báo khi service mở endpoint hoặc WebSocket mới.

- [ ] Mỗi path mới có trong bảng docs/api/README.md, `application.yml` và `SecurityConfig`
- [ ] Thêm ca kiểm vào `GatewayRouteSecurityTest` cho path mới
- [ ] Review mọi PR của người khác có sửa route

Việc này kéo dài tới hết dự án. Mỗi lần thêm route thì ghi một dòng vào mục "Nhật ký".

### NEN-GW-04 Hoàn thiện Gateway

Làm khi các service đã có controller.

- [x] Thay luật theo tiền tố bằng luật theo method và path
- [x] Timeout riêng cho upload và LLM, khớp timeout của ai-service
- [x] Chốt CORS cho bản đóng gói (cho `file://`, không cho `null`, theo docs/api/README.md), làm cùng NEN-DESK-05 của Trường

## Use case

Gateway không có use case riêng. Mọi use case gọi từ desktop đều cần route ở đây.

## Nhật ký

Thêm dòng mới ở cuối bảng sau mỗi lần code.

| Ngày | Người | Mã | Đã làm |
|---|---|---|---|
| 2026-12-13 | Duy | NEN-GW-01 | Thêm `If-None-Match`, `ETag` vào CORS; thêm `GatewayRouteSecurityTest`, `BusinessRoleConverterTest`; sửa bảng route ở docs/api/README.md |
| 2026-12-22 | Duy | NEN-GW-04 | Quyền theo đúng method và path của 7 file OpenAPI; route timeout 120 giây thêm API nghe lại đoạn audio; CORS thêm origin `file://`, header `X-Client-Version`, `Date`. `GatewayRouteSecurityTest` đọc thẳng OpenAPI để đối chiếu. `.\mvnw.cmd -pl api-gateway verify` qua 207 test. Còn thiếu: thử WebSocket trên bộ cài thật cùng NEN-DESK-05 |
| 2026-12-22 | Duy | NEN-GW-04 | Mở PR vào `main` |
| 2026-12-22 | Duy | NEN-GW-02 | Chạy Gateway và các service trên máy, hạ tầng trong Docker: health `UP`, token user demo gọi được 7 miền, `/internal/**` 403, `/admin/**` bằng `USER` 403, thiếu token 401, CORS nhận `file://` và chặn `null`. Còn thiếu: chạy cả hệ thống bằng `docker compose up -d --build` |
| 2026-12-23 | Duy | MINH-09 | Chưa merge. Cho `USER` gọi `PUT /api/v1/teams/{teamId}/members/{userId}/role`. Kiểm: `mvnw -pl api-gateway verify` qua |
| 2026-12-23 | Duy | DUY-07 | Chưa merge. Cho `USER` gọi `POST /api/v1/meetings/{meetingId}/call-token` (C18). Kiểm: `mvnw -pl api-gateway test` qua, gồm đối chiếu OpenAPI |
