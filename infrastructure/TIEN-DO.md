# Tiến độ hạ tầng

| Mục | Nội dung |
|---|---|
| Người phụ trách | Minh |
| Nhánh | `dev/minh` |
| Phạm vi | `docker-compose*.yml`, `infrastructure/` (Kafka, Keycloak, MinIO), CI của repo |
| Tài liệu | [docs/local-development.md](../docs/local-development.md), [service-skeleton.md](../docs/architecture/service-skeleton.md), mục "Cài đặt GitHub" của [WORKFLOW.md](../WORKFLOW.md) |

File này ghi phần đã làm của hạ tầng. Link PR, kết quả review và ngày merge vẫn ghi ở file chia việc trên Google Sheet. Cách cập nhật file này ở mục "Cập nhật file tiến độ" của [WORKFLOW.md](../WORKFLOW.md).

Trạng thái dùng chung: `Chưa bắt đầu`, `Đang làm`, `Cần sửa`, `Chờ review`, `Đã merge`, `Tạm hoãn`.

## Việc nền

Việc nền không có dòng riêng trên file chia việc. Người phụ trách theo dõi ở đây.

| Mã | Giai đoạn | Việc | Ưu tiên | Trạng thái |
|---|---|---|---|---|
| NEN-INFRA-01 | 1 | Chạy thử toàn bộ khung ở mốc M1 | M | Đang làm |
| NEN-INFRA-02 | 1 | CI và bảo vệ nhánh `main` | S | Đang làm |

### NEN-INFRA-01 Chạy thử toàn bộ khung ở mốc M1

Cả nhóm báo lỗi khởi động service của mình. Phần Gateway làm cùng Duy (NEN-GW-02 ở [api-gateway/TIEN-DO.md](../api-gateway/TIEN-DO.md)).

- [ ] `docker compose up -d --build` lên đủ container
- [ ] Flyway chạy xong 7 database
- [x] Keycloak import realm, đăng nhập được user demo
- [ ] `kafka-init` tạo đủ topic, thoát với mã 0
- [x] Mỗi service đọc được token của user demo
- [ ] Sửa lỗi khởi động nếu có, ghi lại vào docs/local-development.md

Xong khi đạt mốc M1 ở [docs/plans/phase-1.md](../docs/plans/phase-1.md).

### NEN-INFRA-02 CI và bảo vệ nhánh `main`

- [ ] Cài GitHub theo mục "Cài đặt GitHub" của WORKFLOW.md: `main` bắt buộc PR, ít nhất 1 approve, chỉ cho merge commit, cấm force push. Phần này người có quyền admin repo bấm trên GitHub
- [x] GitHub Actions chạy `./mvnw -B verify` cho các service Java
- [x] GitHub Actions chạy `pytest` trong ai-service
- [x] GitHub Actions chạy `npm run lint` và `npm run build` của desktop-app (thêm khi NEN-DESK-01 xong)

Xong khi PR mới vào `main` tự chạy CI và không merge được nếu chưa có approve.

## Use case

Hạ tầng không có use case riêng.

## Nhật ký

Thêm dòng mới ở cuối bảng sau mỗi lần làm.

| Ngày | Người | Mã | Đã làm |
|---|---|---|---|
| 2026-12-13 | Minh | | Tạo file tiến độ. Khung compose, realm Keycloak, `init-topics.sh`, bucket MinIO và seed demo đã có từ commit `5bf8b65`, chưa chạy thử |
| 2026-12-22 | Duy | NEN-INFRA-01 | Đổi image của `minio` và `minio-init` sang `bitnamilegacy/minio:2025.7.23` vì `minio/minio`, `minio/mc` không còn tải công khai được. Kiểm: `docker compose config` hai file, chạy riêng `minio` và `minio-init` với volume trống, tạo đủ 2 bucket private, tải lên và đọc lại được sau khi tạo lại container. Chưa chạy `docker compose up` toàn hệ thống |
| 2026-12-22 | Duy | NEN-INFRA-01 | Làm thay Minh. Thêm `keycloak-init` nạp 4 tài khoản của nhóm từ `team-users.json` bằng partialImport, giữ ID cố định, chạy được trên Keycloak đã có dữ liệu. Thêm `chay-local.bat`, `tat-local.bat` và `TAI-KHOAN.txt`. Kiểm: `docker compose config` hai file, `keycloak-init` chạy hai lần đều thoát mã 0, 4 tài khoản đăng nhập qua Gateway và thấy "Nhóm MeetMate". Script thử trên cổng khác, thay lệnh bật hạ tầng bằng `config`. Chưa chạy `docker compose up` toàn hệ thống từ volume trống |
| 2026-12-22 | Duy | NEN-INFRA-01 | Làm thay Minh. Thêm scope `kc-admin-api` cho client `meetmate-auth-service` trong `meetmate-realm.json`; `init-users.sh` gắn scope này cho realm đã tạo từ trước. Kiểm: chạy script hai lần trên Keycloak đang có dữ liệu, và nạp file realm vào một Keycloak tạm, cả hai gọi Admin API được 200. Chưa chạy `docker compose up -d --build` cho cả hệ thống |
| 2026-12-22 | Duy | NEN-INFRA-02 | Làm thay Minh. Thêm `.github/workflows/ci.yml` gồm ba job: Java, ai-service với MySQL, desktop trên Windows. Đã chạy các lệnh kiểm tương ứng trên máy; workflow chưa chạy lần nào trên GitHub, lần đầu là khi mở PR. Còn bảo vệ nhánh `main`: người có quyền admin repo bấm trên GitHub |
| 2026-12-23 | Duy | NEN-INFRA-01 | Làm thay Minh, cần báo Minh. Chưa merge. Thêm topic `participant.media-changed` vào `init-topics.sh`. Chưa chạy trên broker thật |
| 2026-12-23 | Duy | NEN-INFRA-01 | Làm thay Minh, cần báo Minh. Chưa merge. Thêm `LIVEKIT_URL`, `LIVEKIT_API_KEY`, `LIVEKIT_API_SECRET` vào `.env.sample` và meeting-service trong `docker-compose.yml` (C18). Không thêm container. Kiểm: đọc được YAML, chưa chạy `docker compose up` |
