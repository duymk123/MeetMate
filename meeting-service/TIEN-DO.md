# Tiến độ meeting-service

| Mục | Nội dung |
|---|---|
| Người phụ trách | Duy |
| Nhánh | `dev/duy` |
| Tài liệu | [03-meeting.md](../docs/use-cases/03-meeting.md), [05-minutes.md](../docs/use-cases/05-minutes.md), [meeting-service-openapi.yaml](../docs/api/meeting-service-openapi.yaml), [docs/database/meeting](../docs/database/meeting), [docs/kafka/events.md](../docs/kafka/events.md), [service-skeleton.md](../docs/architecture/service-skeleton.md) |

File này ghi phần code đã làm của service. Link PR, kết quả review và ngày merge vẫn ghi ở file chia việc trên Google Sheet. Cách cập nhật file này ở mục "Cập nhật file tiến độ" của [WORKFLOW.md](../WORKFLOW.md).

Trạng thái dùng chung: `Chưa bắt đầu`, `Đang làm`, `Cần sửa`, `Chờ review`, `Đã merge`, `Tạm hoãn`.

## Việc nền

Việc nền không có dòng riêng trên file chia việc. Người phụ trách theo dõi ở đây.

| Mã | Giai đoạn | Việc | Ưu tiên | Trạng thái |
|---|---|---|---|---|
| NEN-MEET-01 | 1 | Xử lý thành viên bị xóa khỏi nhóm | M | Đã merge |
| NEN-MEET-02 | 2 | API nội bộ meetings | M | Đã merge |

### NEN-MEET-01 Xử lý thành viên bị xóa khỏi nhóm

Consumer `team.member-removed`: bỏ người khỏi cuộc họp chưa kết thúc. Cần bảng `meetings`, `meeting_participants` của UC-MEET-01 trước. Làm sớm ở giai đoạn 1 với message mẫu, ghép với team-service thật ở giai đoạn 2.

- [x] Consumer nghe topic `team.member-removed`, dedup bằng `processed_events`
- [x] Chuyển người đó sang `REMOVED` ở mọi cuộc họp `SCHEDULED`, `LIVE`, `PAUSED` của nhóm
- [x] Cuộc họp đang diễn ra thì phát `participant.left` lý do `REMOVED` qua outbox
- [x] Payload sai hợp đồng đi thẳng `meeting.dlq`; lỗi tạm thời retry 1, 2, 4 giây rồi vào DLQ (docs/kafka/events.md)
- [x] Test bằng [team.member-removed.json](../docs/kafka/samples/team.member-removed.json), gửi lặp cùng message không đổi dữ liệu lần hai

Xong khi test consumer qua và gửi message mẫu vào Kafka thấy dữ liệu đổi đúng. Minh phát sự kiện ở UC-TEAM-04, UC-TEAM-05.

### NEN-MEET-02 API nội bộ meetings

Nam, Trường, Minh gọi các API này. Endpoint và bên được gọi theo `x-allowed-callers` trong meeting-service-openapi.yaml.

| Endpoint | Bên gọi |
|---|---|
| `GET /internal/meetings/{meetingId}` | ai-service, task-service |
| `GET /internal/meetings/{meetingId}/participants/{userId}` | ai-service, focus-service, notification-service |
| `GET /internal/meetings/viewable` | ai-service |

- [x] Ba endpoint trả đúng schema trong OpenAPI
- [x] Chỉ nhận token `client_credentials` của service có trong `x-allowed-callers`, service khác bị 403
- [x] Test controller cho trường hợp đúng, cuộc họp không tồn tại, bên gọi sai

Xong khi `.\mvnw.cmd -pl meeting-service verify` qua và Nam gọi được từ ai-service (hoặc từ mock).

## Use case

Mã việc lấy theo file chia việc. Cột "Cần nền" là việc nền phải xong trước khi ghép thật.

| Mã việc | Use case | Tên | Giai đoạn | Trạng thái | Cần nền |
|---|---|---|---|---|---|
| DUY-01 | UC-MEET-01 | Lên lịch cuộc họp | 1 | Đã merge | NEN-TEAM-01 (team-service) |
| DUY-02 | UC-MEET-02 | Sửa, hủy cuộc họp | 1 | Đã merge | NEN-TEAM-01 (team-service) |
| DUY-03 | UC-MEET-03 | Xem lịch và danh sách cuộc họp | 1 | Đã merge | |
| DUY-06 | UC-MEET-04 | Đọc và đồng ý điều khoản ghi âm, giám sát | 2 | Đã merge | |
| DUY-07 | UC-MEET-05 | Tham gia cuộc họp | 2 | Đã merge | |
| DUY-08 | UC-MEET-06 | Bắt đầu cuộc họp | 2 | Đã merge | |
| DUY-09 | UC-MEET-07 | Tạm dừng, tiếp tục ghi âm | 2 | Đã merge | |
| DUY-10 | UC-MEET-09 | Kết thúc cuộc họp | 2 | Đã merge | |
| DUY-13 | UC-MEET-08 | Đánh dấu thời điểm quan trọng | 3 | Đã merge | |
| DUY-14 | UC-SUM-01 | Tự động tạo tóm tắt sau họp | 3 | Đã merge | |
| DUY-15 | UC-SUM-02 | Xem biên bản | 3 | Đã merge | |
| DUY-16 | UC-SUM-03 | Chỉnh sửa biên bản | 3 | Đã merge | |
| DUY-17 | UC-SUM-04 | Tạo lại tóm tắt | 3 | Đã merge | |
| DUY-18 | UC-SUM-05 | Phát hành biên bản | 3 | Đã merge | |
| DUY-28 | UC-FOCUS-01 | Bật, tắt và cấu hình giám sát cho cuộc họp | 4 | Đã merge | |
| DUY-31 | UC-MEET-10 | Nhập file ghi âm có sẵn để xử lý | 5 | Đã merge | NAM-14 (ai-service: upload, `/internal/recordings`) |
| DUY-32 | UC-SUM-06 | Xuất biên bản ra Markdown, DOCX, PDF | 5 | Đã merge | NEN-TASK-02 (task-service) |
| DUY-33 | UC-ADM-05 | Xem thống kê sử dụng hệ thống | 5 | Đã merge | |
| NAM-18 | UC-ADM-05 | Số cuộc họp tạo trong kỳ theo trạng thái | 5 | Đã merge | DUY-33 |

Chi tiết phần việc của từng dòng ở cột "Phần việc cần làm" của file chia việc.

## Nhật ký

Thêm dòng mới ở cuối bảng sau mỗi lần code.

| Ngày | Người | Mã | Đã làm |
|---|---|---|---|
| 2026-12-13 | Duy | | Tạo file tiến độ. Repo mới có khung service, chưa có entity nghiệp vụ |
| 2026-12-13 | Duy | DUY-01 | `POST /api/v1/meetings`: Idempotency-Key và `request_hash`, gọi team `/members`, `/meeting-defaults` (`TeamClient`), kiểm người được mời, camera theo chính sách nhóm, chụp cài đặt nhóm, chế độ thu âm, outbox `meeting.scheduled`. Entity `Meeting`, `AgendaItem`, `MeetingParticipant`. Kiểm: `.\mvnw.cmd -pl meeting-service clean verify` qua 30 test; chạy thử với MySQL `meeting-db` thật và team-service giả lập: 201, gửi lặp 200, khác nội dung 409, họp ngay 201, outbox đúng payload. Chưa chạy qua Gateway và Keycloak; chưa ghép team-service thật (NEN-TEAM-01). `meetingVersion` đầu tiên là 0 theo cột `version`, file mẫu ghi 1 |
| 2026-12-13 | Duy | DUY-01 | PR #3 đã merge vào `main` |
| 2026-12-13 | Duy | DUY-02 | `PATCH /api/v1/meetings/{id}`: chỉ chủ trì, chỉ khi SCHEDULED (409 `INVALID_STATE` kèm `currentStatus`), kiểm `version` (409 `CONCURRENT_UPDATE`); trường bỏ trống giữ nguyên, `externalMeetingUrl: null` là xóa link; `inviteeIds` là danh sách đầy đủ sau khi sửa, người bị bỏ chuyển `REMOVED` kèm `removed_at`, mời lại dùng lại dòng cũ; đổi `captureMode` hoặc `focusPolicy` thì `termsVersion` tăng; không đổi gì thì không ghi và không phát sự kiện; outbox `meeting.updated`. `POST /api/v1/meetings/{id}/cancel`: cập nhật có điều kiện `status = SCHEDULED`, lý do tối đa 500 ký tự, outbox `meeting.cancelled`; thêm mã `INVALID_STATE`. Kiểm: `.\mvnw.cmd -pl meeting-service clean verify` qua 58 test; chạy thử với MySQL `meeting-db` thật và team-service giả lập: sửa 200, version cũ 409, bỏ rồi mời lại người được mời, thay agenda 2 thành 4 mục, gửi lại không đổi gì 200 không có sự kiện, hủy 200, hủy lần hai và sửa sau hủy 409, outbox đúng payload. Chưa chạy qua Gateway và Keycloak; chưa ghép team-service thật (NEN-TEAM-01) |
| 2026-12-16 | Duy | DUY-03 | `GET /api/v1/meetings/me` (cuộc họp tôi được mời, lọc theo `teamId` tùy chọn, trừ `REMOVED`), `GET /api/v1/meetings?teamId=` (kiểm thành viên bằng `TeamClient.getMember` gọi team `/internal/teams/{teamId}/members/{userId}`, không là thành viên thì 404; thêm cuộc họp `ENDED` có biên bản đã phát hành mà người gọi không được mời, `access = MINUTES_ONLY`, khi `status` để trống hoặc có `ENDED`), `GET /api/v1/meetings/{meetingId}` (chỉ người được mời chưa `REMOVED`, có `minutesStatus`). Lọc `status` lặp được, `from` gồm mốc và `to` không gồm mốc theo `scheduledStartAt`, `q` theo tiêu đề tối đa 100 ký tự; `size` 1 đến 50, ngoài khoảng trả 400; sort chỉ `scheduledStartAt`, `createdAt`, mặc định `scheduledStartAt,asc`, thêm `id` để thứ tự ổn định. Danh sách đọc bằng một câu SQL (`MeetingQueriesImpl`, JdbcTemplate) gồm chủ trì, `consentRequired`, `minutesStatus`. `pauses` trong chi tiết vẫn rỗng tới UC-MEET-07. Kiểm: `.\mvnw.cmd -pl meeting-service clean verify` qua 83 test. Chưa chạy câu SQL trên MySQL `meeting-db` thật (người dùng bảo bỏ qua bước này), chưa chạy qua Gateway và Keycloak, chưa ghép team-service thật (NEN-TEAM-01) |
| 2026-12-19 | Duy | DUY-06 | `GET /api/v1/meetings/{id}/terms`: điều khoản sinh từ chính sách cuộc họp (`MeetingTermsBuilder`), phần RECORDING và TRANSCRIPTION luôn có, EXTERNAL_LLM khi `llmMode = EXTERNAL_API` (C04), FOCUS khi bật giám sát (C05, C06, C13), kèm `myConsent`. `POST /consent`: khóa chia sẻ dòng `meetings` (`findByIdForShare`) để lần sửa chính sách chờ, `termsVersion` khác bản hiện tại trả 409 `TERMS_OUTDATED`, cuộc họp ENDED hoặc CANCELLED trả 409 `INVALID_STATE`, gửi lặp trả đồng ý cũ, hai request song song thua `uk_meeting_consents_version` thì trả bản đã lưu; lưu `terms_snapshot`. Entity `MeetingConsent`. Số ngày giữ audio lấy từ `meetmate.participation.audio-retention-days` (mặc định 7 theo C13), chưa đọc giá trị admin chỉnh ở UC-ADM-04. Kiểm: `.\mvnw.cmd -pl meeting-service clean verify` qua 126 test. Chưa chạy trên MySQL `meeting-db` thật (người dùng bảo bỏ qua), nên câu JPQL và native query mới chưa được kiểm lúc khởi động; chưa chạy qua Gateway và Keycloak |
| 2026-12-19 | Duy | DUY-07 | `POST /join`: kiểm được mời, trạng thái, đồng ý bản hiện tại (409 `CONSENT_REQUIRED`), giờ mở V06 khi SCHEDULED (409 `MEETING_NOT_OPEN_YET` kèm `opensAt`); INVITED hoặc LEFT sang JOINED bằng cập nhật có điều kiện, outbox `participant.joined`; đang JOINED thì chỉ ghi heartbeat, trả 200 không phát sự kiện; `JoinResult` có `sendsAudio`, `audioWsPath` (null khi máy không gửi audio, C02), `topics`, `heartbeatIntervalSeconds`. `POST /heartbeat` 204, không JOINED hoặc cuộc họp đã kết thúc trả 409 `INVALID_STATE`; không tăng `version` của dòng người tham gia. `POST /leave` 204, JOINED sang LEFT, outbox `participant.left` lý do LEFT; cuộc họp đã kết thúc thì chỉ đổi trạng thái. `GET /participants`: người được mời trừ REMOVED, chủ trì đứng đầu. `ParticipantTimeoutScheduler` mỗi 30 giây chuyển LEFT người quá 2 phút không heartbeat trong cuộc họp SCHEDULED, LIVE, PAUSED, outbox `participant.left` lý do CONNECTION_TIMEOUT. Tên hiển thị giữ bản chụp lúc mời. Tách `MeetingRules` dùng chung với `MeetingServiceImpl`. Kiểm và phần chưa chạy như dòng DUY-06 |
| 2026-12-19 | Duy | DUY-02, DUY-03, DUY-06, DUY-07 | Người dùng xác nhận đã merge vào `main` (DUY-06, DUY-07 qua PR #14) |
| 2026-12-19 | Duy | DUY-08 | `POST /api/v1/meetings/{id}/start` (`MeetingLifecycleController`, `MeetingLifecycleServiceImpl`): chỉ chủ trì; kiểm SCHEDULED (409 `INVALID_STATE` kèm `currentStatus`), giờ mở V06 (409 `MEETING_NOT_OPEN_YET` kèm `opensAt`), chủ trì đồng ý bản hiện tại (409 `CONSENT_REQUIRED`), chủ trì đang JOINED (409 `HOST_NOT_JOINED`, mã mới); SCHEDULED sang LIVE bằng cập nhật có điều kiện, `started_at`, `auto_end_at` cộng `meetmate.lifecycle.max-duration-minutes` (V07, 240), tăng `version`; outbox `meeting.started` với `participants[]` trừ REMOVED. Kiểm: `.\mvnw.cmd -pl meeting-service clean verify` qua 144 test. Chưa chạy trên MySQL `meeting-db` thật, nên các câu JPQL và native query mới chưa được kiểm lúc khởi động; chưa chạy qua Gateway và Keycloak |
| 2026-12-19 | Duy | DUY-09 | `POST /pause`, `POST /resume`: chỉ chủ trì, LIVE và PAUSED đổi qua lại bằng cập nhật có điều kiện, tăng `version`; entity `MeetingPause`, mốc `paused_at_ms`, `resumed_at_ms` tính mili giây từ `started_at`; outbox `meeting.paused`, `meeting.resumed` (`meetingVersion`, `offsetMs`, `changedBy`). `pauses` trong MeetingDetail giờ đọc từ `meeting_pauses`. Kiểm và phần chưa chạy như dòng DUY-08 |
| 2026-12-19 | Duy | DUY-10 | `POST /end`: chỉ chủ trì; LIVE hoặc PAUSED sang ENDED (`HOST_ENDED`), mọi người JOINED sang LEFT không phát `participant.left`, khoảng tạm dừng còn mở giữ `resumed_at_ms` null; outbox `meeting.ended` gồm `agenda`, `participants[]` (trừ người REMOVED trước `started_at`), `bookmarks` đọc thẳng `meeting_bookmarks`, `pauses`, `focusPolicy`, `transcriptRetentionDays`, `recordingId` null. Đã ENDED thì trả 200 trạng thái hiện tại, kể cả khi thua scheduler. `MeetingAutoEndScheduler` mỗi 30 giây kết thúc cuộc họp LIVE, PAUSED có `auto_end_at <= now`, lý do `MAX_DURATION`, mỗi cuộc họp một transaction. Nhắc trước 10 phút do desktop làm theo `autoEndAt`. Chưa tạo dòng `minutes` (để UC-SUM-01). Kiểm và phần chưa chạy như dòng DUY-08 |
| 2026-12-19 | Duy | DUY-08, DUY-09, DUY-10 | PR #15 đã merge vào `main` |
| 2026-12-19 | Duy | NEN-MEET-02 | `InternalMeetingController`, `InternalMeetingServiceImpl`: `GET /internal/meetings/{id}` (`InternalMeeting`, `participants` gồm cả REMOVED kèm `status`), `GET /internal/meetings/{id}/participants/{userId}` (`InternalParticipant`, `consentValid` theo `termsVersion` hiện tại, 404 `NOT_A_PARTICIPANT` là mã mới), `GET /internal/meetings/viewable` (ENDED, được mời, chưa REMOVED). Quyền theo `x-allowed-callers` đã có trong `SecurityConfig`, có test 403 cho service sai và cho token người dùng. Kiểm: `.\mvnw.cmd -pl meeting-service clean verify` qua 168 test; native query `findViewableIds` chạy được trên MySQL 8.4 dựng từ `V1__init.sql`. Chưa gọi thử từ ai-service thật |
| 2026-12-19 | Duy | NEN-MEET-01 | `TeamEventsListener` nghe `team.member-removed` qua `EventDecoder`, `TeamMembershipServiceImpl` claim `processed_events` trong cùng transaction. Khóa từng cuộc họp FOR SHARE theo thứ tự id, chuyển người đó sang REMOVED ở cuộc họp SCHEDULED, LIVE, PAUSED; cuộc họp đang diễn ra phát `participant.left` lý do REMOVED, kể cả cho người chưa vào phòng. Chủ trì rời nhóm (người dùng chọn phương án 1): cuộc họp SCHEDULED bị hủy (`meeting.cancelled`, `cancelledBy` là `removedBy`), LIVE, PAUSED kết thúc với `EndReason` mới `HOST_REMOVED`. Đã sửa OpenAPI, events.md, init.sql, database README, 02-team.md, 03-meeting.md (UC-MEET-09 A3), thêm `V2__end_reason_host_removed.sql`. Kiểm: `clean verify` qua 168 test; V1 rồi V2 chạy được trên MySQL 8.4 trong container tạm. Chưa chạy với Kafka thật; các câu JPQL mới chưa được kiểm lúc khởi động |
| 2026-12-19 | Trường | TRUONG-06 | Thêm `displayName` vào `InternalParticipant` (`GET /internal/meetings/{id}/participants/{userId}`): focus-service lưu tên vào phiên giám sát. Đã sửa OpenAPI và hai test của API này. Kiểm: `./mvnw -pl meeting-service verify` qua 168 test |
| 2026-12-19 | Duy | NEN-MEET-01, NEN-MEET-02 | PR #17 đã merge vào `main` |
| 2026-12-19 | Duy | NEN-MEET-01 | Sửa phần sót của PR #17: bỏ người được mời (không phải chủ trì) khỏi cuộc họp SCHEDULED giờ tăng `version` (`MeetingRepository.touch`) và ghi outbox `meeting.updated` với `changedFields` `["inviteeIds"]`, `removedInviteeIds` là người đó, `updatedBy` null, theo bên phát `meeting.updated` ở events.md. Cuộc họp vừa bắt đầu giữa chừng thì không phát. Kiểm: `.\mvnw.cmd -pl meeting-service verify` qua, `TeamMembershipServiceImplTest` thêm 1 test, sửa 1 test |
| 2026-12-19 | Duy | DUY-13 | API bookmark `GET`, `POST`, `DELETE /api/v1/meetings/{id}/bookmarks` (`BookmarkController`, `BookmarkServiceImpl`, entity `MeetingBookmark`). POST khóa cuộc họp FOR UPDATE, cần cuộc họp `LIVE`, người gọi `JOINED`, tối đa 100 (`BOOKMARK_LIMIT_REACHED` mới trong `ErrorCode`). `offsetMs` tính từ `startedAt`, note rỗng lưu null. Xóa chỉ bookmark của mình, trước khi cuộc họp kết thúc; bookmark của người khác trả 404. Không thêm khi `PAUSED`, không phát Kafka, không đẩy STOMP. Kiểm: `BookmarkServiceImplTest` 8 test, `BookmarkControllerTest` 7 test |
| 2026-12-19 | Duy | DUY-14 | `AiEventsListener` nghe `processing.progressed`, `summary.generated`, `processing.failed`; `AiResultServiceImpl` claim `processed_events` trong cùng transaction. Trạng thái job chỉ ghi khi `sequence` lớn hơn `processing_sequence` (`MeetingRepository.updateProcessing`, tăng `version`), map thêm 3 cột `processing_*` vào `Meeting`; không chép `reprocessCount`. `summary.generated`: lần đầu tạo `minutes` DRAFT (`expires_at` theo `minutes_retention_days`), mỗi `generation` thêm một phiên bản AI, giữ nguyên PUBLISHED. `INSUFFICIENT_CONTENT` tạo biên bản rỗng. Cuộc họp không có hoặc chưa ENDED đi DLQ. Kiểm: `AiEventsListenerTest` 2 test với message mẫu, `AiResultServiceImplTest` 8 test; `.\mvnw.cmd -pl meeting-service verify` qua 194 test; jar khởi động được trên MySQL 8.4 trong container tạm (Flyway, schema validate, JPQL mới). Chưa chạy với Kafka thật và ai-service thật, vì ai-service chưa phát các topic này |
| 2026-12-19 | Duy | DUY-13, DUY-14 | Mở PR #22 vào `main` |
| 2026-12-20 | Duy | DUY-15 | `GET /minutes`, `/minutes/versions`, `/minutes/versions/{n}` (`MinutesController`, `MinutesServiceImpl`). Người được mời thấy phiên bản mới nhất; người không được mời chỉ thấy bản đã phát hành, sau khi hỏi team-service là thành viên nhóm (V10). Chưa có biên bản thì `minutes` null kèm `processing`. `purged_at` khác null trả 410 `MINUTES_EXPIRED`. `transcriptAvailable` tính từ `ended_at` cộng `transcript_retention_days`. `actionItemIds` tạm trả rỗng, chờ NEN-TASK-02 (người dùng đồng ý) |
| 2026-12-20 | Duy | DUY-16 | `PUT /minutes`: chủ trì, biên bản `DRAFT`, khóa `minutes` FOR UPDATE, `baseVersionNumber` khác phiên bản mới nhất trả `CONCURRENT_UPDATE` (null khi biên bản rỗng), thêm phiên bản nguồn `HOST`. `POST /minutes/reopen` (UC-SUM-03 A2): `PUBLISHED` về `DRAFT`, giữ `published_version_number` |
| 2026-12-20 | Duy | DUY-17 | `POST /minutes/regenerate`: khóa cuộc họp FOR UPDATE, kiểm ENDED, V11 (`reprocess_count` map vào `Meeting`), job `COMPLETED` hoặc `FAILED` (NOT_STARTED cũng trả `PROCESSING_IN_PROGRESS`), phiên âm còn. `AiClient` gọi `POST /internal/meetings/{id}/reprocess`; 409, 410 giữ nghĩa, lỗi khác thành `AI_SERVICE_UNAVAILABLE` và không tính vào V11. Thêm 5 mã lỗi. Kiểm: `MinutesServiceImplTest` 16, `MinutesControllerTest` 10, `AiClientTest` 3 test; `.\mvnw.cmd -pl meeting-service verify` qua 223 test. Chưa khởi động jar trên MySQL vì Docker Desktop đang tắt; chưa chạy với ai-service thật vì NAM-10 chưa có `/reprocess` |
| 2026-12-20 | Duy | DUY-13, DUY-14 | PR #22 đã merge vào `main` |
| 2026-12-20 | Duy | DUY-15, DUY-16, DUY-17 | Mở PR #25 vào `main` |
| 2026-12-20 | Duy | NEN-MEET-01 | Phần sửa phát `meeting.updated` trong PR #19 đã merge vào `main` |
| 2026-12-20 | Duy | DUY-15, DUY-16, DUY-17 | PR #25 đã merge vào `main` |
| 2026-12-20 | Duy | DUY-18 | `POST /minutes/publish`: chủ trì, khóa `minutes` FOR UPDATE, phải `DRAFT` (đã `PUBLISHED` trả `INVALID_STATE`), `versionNumber` khác phiên bản mới nhất trả `CONCURRENT_UPDATE`, chưa có phiên bản hoặc mọi phần trống trả 400 `MINUTES_EMPTY` (mã mới). Ghi `published_*` và outbox `minutes.published`: `republished` true khi đã từng phát hành, `decisions` là nội dung quyết định không kèm bằng chứng, `aiGenerated` theo nguồn phiên bản. Phát hành lại sau khi mở lại không cần phiên bản mới (mục 9.3, người dùng đồng ý). Kiểm: thêm 3 test `MinutesServiceImplTest`, 1 test `MinutesControllerTest`; `.\mvnw.cmd -pl meeting-service verify` qua 227 test. Chưa khởi động jar trên MySQL vì Docker Desktop đang tắt |
| 2026-12-20 | Duy | DUY-18 | Mở PR #26 vào `main` |
| 2026-12-20 | Duy | DUY-18 | PR #26 đã merge vào `main` |
| 2026-12-20 | Duy | DUY-28 | Đối chiếu UC-FOCUS-01 với code đã có, không sửa code (người dùng đồng ý). Mặc định theo nhóm và camera tắt (`applyFocusPolicy`, DUY-01); camera chỉ bật khi nhóm cho phép lúc tạo và lúc sửa (`CAMERA_NOT_ALLOWED_BY_TEAM`); đổi chính sách thì đổi `termsVersion` và phát `meeting.updated` (`changeFocusPolicy`, DUY-02); tắt giám sát thì điều khoản không có phần giám sát (`MeetingTermsBuilder`); `meeting.started` gửi `focusPolicy` gồm `appExceptions` (DUY-07). Test đã có: `MeetingServiceImplTest`, `MeetingUpdateCancelTest`, `ParticipationServiceImplTest`, `MeetingLifecycleServiceImplTest`. Kiểm: `.\mvnw.cmd -pl meeting-service verify` qua 227 test |
| 2026-12-20 | Duy | DUY-28 | Mở PR #29 vào `main` |
| 2026-12-20 | Duy | DUY-28 | PR #29 đã merge vào `main` |
| 2026-12-20 | Duy | DUY-31 | `POST /meetings/imports` (`MeetingImportController`, `MeetingImportServiceImpl`). Kiểm `consentConfirmed` (`CONSENT_REQUIRED` 400 qua `BusinessException.withStatus`), `occurredAt` không ở tương lai, thành viên nhóm, người tham gia. Gọi ai-service `GET /internal/recordings/{id}?userId=`: 404, khác nhóm, khác chủ, `USED` hoặc đã gắn cuộc họp khác đều là `RECORDING_NOT_READY`. Tạo cuộc họp `ENDED`, `IMPORT`, `IMPORTED`, tắt giám sát, chụp cài đặt nhóm. `endedAt` là `occurredAt` cộng thời lượng file, không quá hiện tại. Bỏ trống người tham gia thì chỉ có chủ trì, mọi người ở `INVITED`. Outbox `meeting.ended` kèm `recordingId`. Thêm cột `recording_id`, `import_consent_confirmed_at` vào entity, mã `RECORDING_NOT_READY`. NAM-14 chưa làm nên test dùng `MockRestServiceServer` theo schema `Recording` |
| 2026-12-20 | Duy | DUY-32 | `GET /minutes/export?format=md\|docx\|pdf` (`MinutesExportController`, `MinutesExportServiceImpl`). Chọn phiên bản theo quyền như `GET /minutes`; người không được mời chỉ xuất bản đã phát hành. Nhãn "Bản nháp, chưa phát hành" khi phiên bản khác bản đã phát hành, "Do AI tạo" khi nguồn AI. Bảng công việc từ task-service `GET /internal/tasks` (`TaskClient`), lỗi thành `EXPORT_FAILED`. Thư viện: Apache POI 5.4.1 (DOCX), OpenPDF 1.3.43 kèm `openpdf-fonts-extra` (Liberation Sans). Tên file `<ngày>-<tiêu đề bỏ dấu>.<đuôi>`. A2 tạm hoãn: `includeTranscript=true` trả `VALIDATION_ERROR` vì ai-service chưa có API nội bộ trả phiên âm, cần Nam thêm. Đã ghi vào OpenAPI |
| 2026-12-20 | Duy | DUY-33 | `GET /admin/meetings/stats?period=` (`AdminMeetingController`, `MeetingStatsServiceImpl`). Làm theo `MeetingStats` của OpenAPI (`byCaptureMode`), không theo câu "số cuộc họp theo trạng thái" của UC-ADM-05. Cách đếm ghi trong OpenAPI. Tổng phút tính ở Java từ `startedAt`, `endedAt` để không dùng hàm ngày giờ riêng của MySQL |
| 2026-12-20 | Duy | DUY-31, DUY-32, DUY-33 | Kiểm: `MeetingImportServiceImplTest` 7, `MinutesExportServiceImplTest` 8 (đọc lại chữ tiếng Việt từ DOCX và PDF), `MeetingStatsServiceImplTest` 2, `RecordingAndTaskClientTest` 3, `ImportExportStatsControllerTest` 7. `.\mvnw.cmd -pl meeting-service verify` qua 254 test. Chưa chạy với MySQL, Kafka, ai-service và task-service thật vì Docker Desktop đang tắt |
| 2026-12-20 | Duy | DUY-31, DUY-32, DUY-33 | Mở PR #30 vào `main` |
| 2026-12-22 | Nam | NAM-18 | Bổ sung byStatus cho GET /api/v1/admin/meetings/stats và OpenAPI. Đếm đủ 5 trạng thái theo createdAt, giữ meetingsHeld theo endedAt. Chạy `.\mvnw.cmd -o -pl meeting-service verify` qua 256 test, gồm kiểm thử hai biên thời gian trên MySQL 8.4 riêng (schema nam18_stats, đặt `NAM18_MYSQL_PORT` và `NAM18_MYSQL_PASSWORD`). |
| 2026-12-22 | Nam | NAM-10, NAM-17, NAM-18 | Đồng bộ hạn audio trước khi bắt đầu và buộc đồng ý lại khi đổi hạn, giữ bản chụp khi LIVE và PAUSED. Flyway V3. Phân biệt REPROCESS_LIMIT_REACHED với PROCESSING_IN_PROGRESS. Chạy `mvnw.cmd -o -pl meeting-service,task-service verify` qua 260 test meeting, gồm MySQL riêng. |
| 2026-12-22 | Duy | DUY-04 đến DUY-17, DUY-32 | Màn hình desktop của lịch họp, tạo họp, phòng chờ, phòng họp, biên bản, xuất file (chi tiết ở `desktop-app/TIEN-DO.md`). Chạy thật qua Gateway: họp hai người, tạm dừng, kết thúc, sửa biên bản, phát hành lại, xuất DOCX, PDF, Markdown |
| 2026-12-23 | Duy | DUY-07 | Chưa merge. UC-MEET-05 A6: heartbeat nhận thêm `micOn`, `cameraOn` (tùy chọn), lưu `meeting_participants.mic_on`, `camera_on` (V4), phát `participant.media-changed` khi đổi; danh sách người trả hai trường này. Điều khoản có camera thêm một câu, V4 tăng `terms_version` của cuộc họp `SCHEDULED` dùng camera nên phải đồng ý lại. Kiểm: `mvnw -pl meeting-service verify` qua; `*MysqlTest` qua trên MySQL tạm. Broker đang chạy phải chạy lại `kafka-init` để có topic mới |
| 2026-12-23 | Duy | DUY-01, DUY-02, DUY-06, DUY-07, DUY-10, NEN-MEET-01 | Chưa merge. Gọi video trong MeetMate qua LiveKit Cloud (C18). `meetings.call_mode` (V5), `callMode` khi tạo, sửa cuộc họp; điều khoản thêm mục gọi video, đổi `callMode` thì tăng `termsVersion`; `POST /call-token` cấp vé 10 phút (`CallServiceImpl`, `LiveKitClient`); kết thúc, hủy, xóa khỏi nhóm thì báo LiveKit đóng phòng hoặc đưa người ra (`CallRooms`). Cần `LIVEKIT_URL`, `LIVEKIT_API_KEY`, `LIVEKIT_API_SECRET`, thiếu thì trả `CALL_SERVICE_UNAVAILABLE`. Kiểm: `mvnw -pl meeting-service test` 285 test qua (2 test MySQL bỏ qua); V1 đến V5 chạy trên schema tạm của MySQL 8.0.46. Chưa chạy service thật với LiveKit: vé và lệnh đóng phòng đã thử bằng script ký cùng nội dung |
