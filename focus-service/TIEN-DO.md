# Tiến độ focus-service

| Mục | Nội dung |
|---|---|
| Người phụ trách | Trường |
| Nhánh | `dev/truong` |
| Tài liệu | [07-focus.md](../docs/use-cases/07-focus.md), [focus-service-openapi.yaml](../docs/api/focus-service-openapi.yaml), [focus-engine.md](../docs/architecture/focus-engine.md), [docs/database/focus](../docs/database/focus), [docs/kafka/events.md](../docs/kafka/events.md), [service-skeleton.md](../docs/architecture/service-skeleton.md) |

File này ghi phần code đã làm của service. Link PR, kết quả review và ngày merge vẫn ghi ở file chia việc trên Google Sheet. Cách cập nhật file này ở mục "Cập nhật file tiến độ" của [WORKFLOW.md](../WORKFLOW.md).

Trạng thái dùng chung: `Chưa bắt đầu`, `Đang làm`, `Cần sửa`, `Chờ review`, `Đã merge`, `Tạm hoãn`.

## Việc nền

Việc nền không có dòng riêng trên file chia việc. Người phụ trách theo dõi ở đây.

| Mã | Giai đoạn | Việc | Ưu tiên | Trạng thái |
|---|---|---|---|---|
| NEN-FOCUS-01 | 4 | API nội bộ app-catalog | M | Đã merge |

### NEN-FOCUS-01 API nội bộ app-catalog

`GET /internal/app-catalog/items?keys=` cho team-service kiểm ngoại lệ ứng dụng của nhóm (UC-TEAM-06). Cần bảng danh mục ứng dụng theo docs/database/focus trước.

- [x] Endpoint nhận tối đa 50 khóa, trả `found` và `missing` theo focus-service-openapi.yaml
- [x] Chỉ nhận token `client_credentials` của team-service, service khác bị 403
- [x] Seed `app_catalog_items` theo docs/database/focus/README.md (các mục nhóm `MEETING`, `is_system = TRUE`)
- [x] Test controller cho khóa có, khóa không có, quá 50 khóa, bên gọi sai

Xong khi `.\mvnw.cmd -pl focus-service verify` qua. Minh cần endpoint này cho UC-TEAM-06 ở giai đoạn 1, nên làm sớm hơn giai đoạn 4 nếu kịp.

## Use case

Mã việc lấy theo file chia việc. Cột "Cần nền" là việc nền phải xong trước khi ghép thật.

| Mã việc | Use case | Tên | Giai đoạn | Trạng thái | Cần nền |
|---|---|---|---|---|---|
| TRUONG-05 | UC-FOCUS-01 | Bật, tắt và cấu hình giám sát cho cuộc họp | 4 | Đã merge | |
| TRUONG-06 | UC-FOCUS-02 | Theo dõi tín hiệu tập trung trên máy | 4 | Đã merge | NEN-MEET-02 (meeting-service); NEN-DESK-01 (desktop-app) |
| TRUONG-08 | UC-FOCUS-04 | Gửi cảnh báo khi vi phạm kéo dài, chủ trì thấy số người mất tập trung | 4 | Đã merge | NEN-MEET-02 |
| TRUONG-09 | UC-FOCUS-05 | Xem báo cáo tập trung của cuộc họp | 4 | Đã merge | |
| TRUONG-10 | UC-FOCUS-06 | Xem dữ liệu giám sát của bản thân | 4 | Đã merge | |
| TRUONG-11 | UC-FOCUS-07 | Giải trình một cảnh báo | 4 | Đã merge | |
| TRUONG-12 | UC-FOCUS-08 | Xử lý giải trình | 4 | Đã merge | |
| TRUONG-15 | UC-ADM-03 | Cấu hình ngưỡng giám sát mặc định và danh mục ứng dụng | 5 | Đã merge | |
| TRUONG-16 | UC-ADM-04 | Cấu hình thời gian lưu dữ liệu | 5 | Đã merge | |

UC-FOCUS-03 (TRUONG-07) chạy trên desktop, theo dõi ở [desktop-app/TIEN-DO.md](../desktop-app/TIEN-DO.md).

Chi tiết phần việc của từng dòng ở cột "Phần việc cần làm" của file chia việc.

## Nhật ký

Thêm dòng mới ở cuối bảng sau mỗi lần code.

| Ngày | Người | Mã | Đã làm |
|---|---|---|---|
| 2026-12-13 | Trường | | Tạo file tiến độ. Repo mới có khung service, chưa có entity nghiệp vụ |
| 2026-12-18 | Trường | NEN-FOCUS-01 | `GET /internal/app-catalog/items?keys=`: tối đa 50 khóa (quá thì 400 `VALIDATION_ERROR`), trả `found` và `missing` theo thứ tự gửi, khóa lặp chỉ trả một lần, so khớp đúng chữ hoa thường. Chỉ mục `active = TRUE` tính là có (UC-ADM-03: mục đã xóa thì ngoại lệ tự mất). Chỉ `SVC_TEAM`, service khác và token người dùng 403. Migration `V2__seed_catalog.sql`: dòng `focus_settings` `global` theo mục "Ngưỡng theo mức (V14)" của focus-engine.md, 17 mục danh mục seed của focus-engine.md, 3 mục `MEETING` có `is_system = TRUE`. Làm sớm phần đọc của `GET /api/v1/focus/app-catalog` (TRUONG-06) vì SCR-07 cần cho UC-TEAM-06: trả `catalogVersion` và mục đang dùng, `ETag` theo `catalogVersion`, `If-None-Match` trùng thì 304. Kiểm: `.\mvnw.cmd -pl focus-service verify` qua 9 test (H2 chế độ MySQL, dựng bảng từ V1 và chạy V2). Chưa chạy migration trên MySQL `focus-db` thật vì Docker chưa bật. Tên tiến trình trong seed chép từ tài liệu, chưa kiểm trên máy thật |
| 2026-12-19 | Trường | TRUONG-10, TRUONG-11, TRUONG-12 | `GET /focus/me/meetings`, `GET /focus/me/meetings/{meetingId}`, `POST /focus/warnings/{id}/acknowledge`, `/disputes`, `/dispute-resolution`. Bỏ cảnh báo thì tính lại số liệu của người đó trong cùng transaction (`FocusReportCalculator`, dùng lại được cho TRUONG-09), khóa dòng báo cáo để hai quyết định song song không đè nhau. Ghi outbox `focus.warning-disputed`, `focus.dispute-resolved`. Migration V3 thêm `meeting_pauses` vào `meeting_focus_policies`. Đã chạy `./mvnw -pl focus-service verify` (29 test) và chạy V1 đến V3 cùng các API trên MySQL 8.4 thật. Chưa có: dữ liệu thật do TRUONG-05, 06, 08, 09 tạo ra (test tự chèn); notification-service chưa nghe hai topic này nên mới kiểm tới dòng outbox |
| 2026-12-19 | Trường | TRUONG-05, TRUONG-06 | Phần focus-service. `MeetingEventsListener` nghe `meeting.started` (khóa chính sách, ngưỡng chép từ `focus_settings`), `participant.left`, `meeting.ended` (đóng phiên, khoảng tạm dừng, cảnh báo còn mở; lưu `meeting_pauses`), chịu được đảo thứ tự giữa ba topic. `POST /focus/sessions` hỏi quyền qua meeting-service rồi mở hoặc mở lại phiên, `PATCH /focus/sessions/{id}`, `/pause`, `/resume`, `/close`. Ghi outbox `focus.live-status` khi số người đổi. Migration V4 thêm `kind` vào `focus_self_pauses` để khoảng rời phòng rồi vào lại không tính là được giám sát. Cần trường `displayName` mới của `InternalParticipant` (meeting-service, cùng thay đổi này). Kiểm: `./mvnw -pl focus-service verify` qua 54 test; chạy V1 đến V4 cùng các test API trên MySQL 8.4 thật; chạy service với Kafka 3.8.1 thật và message mẫu (dedup, `focus.dlq`, đẩy outbox). Chưa có: gọi meeting-service thật (test dùng `MeetingClient` giả); phần giám sát của SCR-09 và SCR-11, đọc cửa sổ, idle, camera trên desktop; tổng hợp báo cáo khi `meeting.ended` (TRUONG-09); notification-service chưa nghe `focus.live-status` |
| 2026-12-19 | Trường | TRUONG-08, TRUONG-09 | Phần focus-service. `POST /focus/sessions/{id}/warnings` (gửi lặp trả 200), `PATCH /focus/warnings/{id}`, `GET /focus/meetings/{id}/live-status`, `/report`, `/report/participants/{userId}`. `meeting.ended` tạo báo cáo từng người và ghi outbox `focus.report-ready` một lần. Cảnh báo gửi muộn nhận trong 5 phút sau khi họp kết thúc, rồi tính lại số liệu của người đó. Mốc kết thúc do server đặt được sửa về sớm hơn một lần trong cùng thời hạn (migration V5, cột `auto_ended`). `FocusDataPurgeJob` chạy mỗi giờ, xóa dữ liệu từng người khi hết hạn xử lý giải trình, chỉ giữ số liệu không tên (BR-FOCUS-05). Thêm mã lỗi `SIGNAL_NOT_ENABLED`, `REPORT_NOT_READY`. Kiểm: `./mvnw -pl focus-service verify` qua 80 test với Java 25 và `-Djava.version=21`; chạy V1 đến V5 cùng 64 test API trên MySQL 8.4 thật. Chưa có: desktop gửi cảnh báo và số người mất tập trung trong SCR-11 (nửa còn lại của TRUONG-08); notification-service chưa nghe `focus.live-status` và `focus.report-ready`; chưa chạy lại với Kafka thật |
| 2026-12-20 | Trường | TRUONG-06, TRUONG-08 | Phần desktop, chi tiết ở [desktop-app/TIEN-DO.md](../desktop-app/TIEN-DO.md). Service không đổi. TRUONG-06 còn camera (S2, S3) nên vẫn `Đang làm` |
| 2026-12-21 | Trường | TRUONG-06 | Phần desktop của S2, S3 (camera), chi tiết ở [desktop-app/TIEN-DO.md](../desktop-app/TIEN-DO.md). Service không đổi. TRUONG-08 đã merge |
| 2026-12-21 | Trường | TRUONG-15 | `AdminFocusSettingsController` `GET`, `PUT /admin/focus/settings`: kiểm đủ 3 mức × 4 tín hiệu, mỗi ngưỡng 10 đến 1800 giây, từng ngưỡng so riêng Chặt ≤ Vừa ≤ Nhẹ; lỗi trả `fieldErrors` theo ô (`levels.STRICT.S1_OFF_MEETING_APP.nudgeAfterSeconds`, mã `NOT_NULL`, `MIN`, `MAX`, `LEVEL_ORDER`); khóa dòng, so `version`, ghi `admin_audit_logs` `SETTINGS_UPDATED` chỉ phần đã đổi; gửi y nguyên thì không tăng `version`. Entity `FocusSettings` thôi `@Immutable`, không ánh xạ `catalog_version`. `AdminAppCatalogController` `GET`, `POST`, `PUT`, `DELETE /admin/focus/app-catalog/items`: mọi lần sửa khóa dòng `global` trước, tăng `catalog_version`, ghi nhật ký `CATALOG_ITEM_*`; tên tiến trình và từ khóa không trùng mục khác (so như bộ phân loại trên máy), ít nhất một cách nhận diện, dòng lặp tự bỏ; mục hệ thống sửa được trừ nhóm, không xóa được (`CATALOG_ITEM_PROTECTED`); xóa đặt `active = FALSE`, thêm lại khóa đã xóa thì bật lại dòng cũ; khóa sai dạng 404 trước khi tìm vì collation MySQL. Thêm `CATALOG_ITEM_EXISTS`, `CATALOG_ITEM_PROTECTED`, `BusinessException` mang `fieldErrors`. PUT cấu hình nhận cả hai hạn giải trình theo hợp đồng nên phần lưu và kiểm 3 đến 14 ngày của TRUONG-16 đã có; TRUONG-16 còn tab Lưu trữ. Ghi quy tắc vào OpenAPI, focus-engine.md, docs/database/focus/README.md. Kiểm: `AdminFocusSettingsApiTest` 6 test (gồm cuộc họp đã bắt đầu giữ ngưỡng cũ qua `meeting.started` mẫu), `AdminAppCatalogApiTest` 6 test; `./mvnw -pl focus-service verify` qua 92 test. Chưa chạy trên MySQL thật vì Docker không bật; kiểu cột của entity mới theo cùng mẫu với entity đã chạy trên MySQL |
| 2026-12-22 | Trường | TRUONG-16 | Phần focus-service đã có từ TRUONG-15: `PUT /admin/focus/settings` lưu `disputeWindowDays`, `reviewWindowDays` (3 đến 14) và ghi nhật ký; `FocusReportBuilder` đọc hai hạn lúc tạo báo cáo nên báo cáo đã có giữ hạn cũ; `FocusDataPurgeJob` xóa theo `review_deadline`. Thêm test `reportsCreatedAfterSavingUseTheNewWindows` qua mẫu `meeting.ended.json`: báo cáo tạo trước lúc lưu giữ hạn cũ, báo cáo tạo sau dùng hạn mới. Phần audio (`ai_settings.audio_retention_days`, lifecycle MinIO) là NAM-17. Desktop ở [desktop-app/TIEN-DO.md](../desktop-app/TIEN-DO.md). Đã chạy `.\mvnw.cmd -pl focus-service verify` (93 test); thử phá `FocusReportBuilder` hai cách, test đều đỏ. Chưa chạy với MySQL thật vì Docker tắt |
| 2026-12-22 | Duy | TRUONG-16 | Commit của việc này đã có trên `main` |
| 2026-12-23 | Duy | TRUONG-06, TRUONG-08 | Làm thay Trường, cần báo Trường. Chưa merge. V14 mới: S2, S3 nhắc và cảnh báo cùng lúc sau 10 giây ở cả ba mức (V6), `warnAfterSeconds` của S2, S3 được để 0. Kiểm: `mvnw -pl focus-service verify` qua; V1 đến V6 chạy trên MySQL tạm ra đúng ngưỡng |
