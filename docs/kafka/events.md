# Hợp đồng Kafka MeetMate

Tài liệu này ghi mọi topic Kafka của MeetMate: producer, consumer, key, điều kiện phát, các trường của payload và ví dụ JSON. Quy ước chung theo mục 15 COMMON-ARCHITECTURE. Sơ đồ luồng ở [flows.md](flows.md), file mẫu ở [samples/](samples/).

| Phiên bản | Ngày | Trạng thái |
|---|---|---|
| 0.1 | 2026-12-13 | Bản nháp, theo đặc tả use case 0.2 và OpenAPI 0.1 |

## Quy ước chung

### Envelope

Envelope phẳng, các trường nghiệp vụ nằm cùng cấp với ba trường bắt buộc:

| Trường | Kiểu | Quy tắc |
|---|---|---|
| `messageId` | UUID | Sinh một lần khi ghi outbox, bằng `outbox_events.id`. Gửi lại hay replay vẫn giữ nguyên. Consumer dedup theo trường này |
| `eventType` | string | Bằng tên topic. Consumer kiểm khớp topic thật, lệch thì đưa vào DLQ |
| `occurredAt` | date-time UTC | Thời điểm nghiệp vụ xảy ra, không phải lúc gửi lại |
| Trường khóa | UUID | Trường làm Kafka key (`meetingId`, `taskId`...) phải có trong payload và bằng key. Consumer kiểm khớp |

Các quy tắc khác:

| Mục | Quy tắc |
|---|---|
| Tên trường | camelCase. UUID dạng chuỗi 36 ký tự. Thời gian ISO-8601 UTC có hậu tố `Z`. Mốc trong cuộc họp là số nguyên mili giây từ `startedAt`, tên kết thúc bằng `Ms` |
| Trường tùy chọn | Gửi `null`, không bỏ trường. Consumer bỏ qua trường lạ để producer thêm trường mới không làm vỡ consumer cũ |
| Đổi hợp đồng | Thêm trường tùy chọn: tăng phiên bản tài liệu, không đổi topic. Đổi nghĩa, đổi kiểu hoặc xóa trường: tạo topic mới hậu tố `.v2` và chạy song song tới khi consumer chuyển xong |
| Nội dung họp | Payload có văn bản phiên âm hoặc biên bản (`transcript.segment-finalized`, `summary.generated`, `actionitems.extracted`, `minutes.published`) không được log ở producer, consumer, DLQ handler (P13). Log chỉ ghi `messageId`, `eventType`, key |
| Dữ liệu giám sát | Không topic nào mang tên cửa sổ, tiêu đề tab, tên tiến trình hay ảnh camera (BR-FOCUS-01) |

### Producer

- Service Java ghi `outbox_events` trong cùng transaction nghiệp vụ (mục 9.17 COMMON-ARCHITECTURE). Publisher đẩy theo `created_at`, chỉ đánh `PUBLISHED` sau khi broker ACK.
- ai-service (Python) dùng cùng mô hình: bảng `outbox_events` trong MySQL của ai-service, ghi trong cùng transaction SQLAlchemy với kết quả. Một task nền `aiokafka` đẩy outbox với `acks=all` và `enable_idempotence=True`.
- Producer dùng `StringSerializer`, không gửi header kiểu Java (`spring.json.add.type.headers=false`).

### Consumer

- Mỗi service một `group-id` dạng `meetmate-<service>`. Mỗi service có một DLQ `<service>.dlq` (`meeting.dlq`, `task.dlq`, `focus.dlq`, `ai.dlq`, `notification.dlq`). Message vào DLQ giữ key và payload gốc, thêm header `x-original-topic`, `x-error-code`.
- Dedup bằng bảng `processed_events (id = messageId)`. Claim dedup bằng INSERT trong cùng transaction với thay đổi nghiệp vụ.
- Payload sai hợp đồng (JSON hỏng, thiếu trường bắt buộc, `eventType` hoặc key lệch): không retry, đưa thẳng vào DLQ.
- Lỗi tạm thời (DB, service khác không phản hồi): retry 1, 2, 4 giây, hết lượt thì vào DLQ. Gửi DLQ thất bại thì không commit offset.
- Thứ tự chỉ được giữ trong một topic theo cùng key. Consumer nghe nhiều topic của một cuộc họp phải chịu được đảo thứ tự giữa các topic. Ví dụ meeting-service có thể nhận `processing.progressed` trạng thái `SUMMARIZING` sau `summary.generated`; nó so `sequence` và bỏ bản cũ hơn.

### Tạo topic

Script `infrastructure/kafka/init-topics.sh` tạo topic với `--if-not-exists`; broker tắt `auto.create.topics.enable`. Dev: 3 partition, replication factor 1. Riêng `transcript.segment-finalized` có 6 partition vì lưu lượng cao nhất.

| Topic | Retention | Ghi chú |
|---|---|---|
| Mặc định | 7 ngày | Đủ để consumer chậm đọc lại |
| `transcript.segment-finalized` | 1 ngày | Desktop vào muộn lấy phiên âm qua REST, không đọc lại topic |
| `focus.live-status` | 1 giờ | Chỉ có giá trị khi cuộc họp đang diễn ra |
| `*.dlq` | 14 ngày | Đủ thời gian để nhóm xem và phát lại |

## Bảng topic

Topic có dấu (mới) phát sinh khi viết tài liệu này, đã thêm vào mục 7.3 SYSTEM-OVERVIEW.

| Topic | Producer | Consumer | Key |
|---|---|---|---|
| [`user.registered`](#userregistered) | auth | notification | `userId` |
| [`team.member-invited`](#teammember-invited) | team | notification | `teamId` |
| [`team.member-joined`](#teammember-joined) | team | notification | `teamId` |
| [`team.member-removed`](#teammember-removed) | team | meeting, task, notification | `teamId` |
| [`meeting.scheduled`](#meetingscheduled) | meeting | notification | `meetingId` |
| [`meeting.updated`](#meetingupdated) | meeting | notification | `meetingId` |
| [`meeting.cancelled`](#meetingcancelled) | meeting | notification | `meetingId` |
| [`meeting.started`](#meetingstarted) | meeting | ai, focus, notification | `meetingId` |
| [`meeting.paused`](#meetingpaused-meetingresumed) | meeting | ai, notification | `meetingId` |
| [`meeting.resumed`](#meetingpaused-meetingresumed) | meeting | ai, notification | `meetingId` |
| [`meeting.ended`](#meetingended) | meeting | ai, focus, notification | `meetingId` |
| [`participant.joined`](#participantjoined) | meeting | notification | `meetingId` |
| [`participant.left`](#participantleft) | meeting | ai, focus, notification | `meetingId` |
| [`participant.media-changed`](#participantmedia-changed) (mới) | meeting | notification | `meetingId` |
| [`minutes.published`](#minutespublished) | meeting | notification | `meetingId` |
| [`transcript.segment-finalized`](#transcriptsegment-finalized) | ai | notification | `meetingId` |
| [`processing.progressed`](#processingprogressed) (mới) | ai | meeting, notification | `meetingId` |
| [`summary.generated`](#summarygenerated) | ai | meeting, notification | `meetingId` |
| [`actionitems.extracted`](#actionitemsextracted) | ai | task | `meetingId` |
| [`processing.failed`](#processingfailed) | ai | meeting, notification | `meetingId` |
| [`tasks.suggested`](#taskssuggested) | task | notification | `meetingId` |
| [`tasks.unassigned`](#tasksunassigned) (mới) | task | notification | `teamId` |
| [`task.assigned`](#taskassigned) | task | notification | `taskId` |
| [`task.status-changed`](#taskstatus-changed) | task | notification | `taskId` |
| [`task.due-soon`](#taskdue-soon-taskoverdue) | task (scheduler) | notification | `taskId` |
| [`task.overdue`](#taskdue-soon-taskoverdue) | task (scheduler) | notification | `taskId` |
| [`focus.live-status`](#focuslive-status) | focus | notification | `meetingId` |
| [`focus.report-ready`](#focusreport-ready) | focus | notification | `meetingId` |
| [`focus.warning-disputed`](#focuswarning-disputed) (mới) | focus | notification | `warningId` |
| [`focus.dispute-resolved`](#focusdispute-resolved) | focus | notification | `warningId` |

Consumer theo service:

| Service | Nghe | Làm gì |
|---|---|---|
| meeting | `team.member-removed`, `processing.progressed`, `summary.generated`, `processing.failed` | Bỏ người khỏi cuộc họp chưa kết thúc; cập nhật trạng thái xử lý; tạo phiên bản biên bản |
| task | `team.member-removed`, `actionitems.extracted` | Bỏ người phụ trách; tạo việc `SUGGESTED` |
| focus | `meeting.started`, `participant.left`, `meeting.ended` | Khóa chính sách; đóng phiên của người rời; tổng hợp báo cáo |
| ai | `meeting.started`, `meeting.paused`, `meeting.resumed`, `participant.left`, `meeting.ended` | Mở luồng; ghi mốc tạm dừng; đóng luồng của người bị bỏ; chạy job sau họp |
| notification | Mọi topic còn lại trong bảng trên | Tạo thông báo, gửi email, đẩy STOMP |

## Mẫu ID dùng trong ví dụ

| Đối tượng | ID |
|---|---|
| Nhóm "Nhóm đồ án MeetMate" | `aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa` |
| Người dùng Lan (trưởng nhóm, chủ trì) | `11111111-1111-4111-8111-111111111111` |
| Người dùng Minh | `22222222-2222-4222-8222-222222222222` |
| Người dùng Hà | `33333333-3333-4333-8333-333333333333` |
| Cuộc họp "Họp sprint 3" | `bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb` |
| Công việc | `cccccccc-cccc-4ccc-8ccc-cccccccccccc` |
| Cảnh báo | `dddddddd-dddd-4ddd-8ddd-dddddddddddd` |
| Đoạn phiên âm | `eeeeeeee-eeee-4eee-8eee-eeeeeeeeeee1`, `...eee2` |
| Lời mời | `ffffffff-ffff-4fff-8fff-ffffffffffff` |

---

## auth-service

### user.registered

| Mục | Nội dung |
|---|---|
| Producer | auth-service, UC-AUTH-01 bước 7 |
| Consumer | notification-service: lưu `user_directory` (userId, email, tên hiển thị) để tìm người nhận theo email, rồi tạo thông báo trong app cho các lời mời nhóm đang chờ gửi tới email này |
| Key | `userId` |
| Điều kiện phát | Tạo user ở Keycloak và `user_profiles` thành công |

| Trường | Kiểu | Bắt buộc | Mô tả |
|---|---|---|---|
| `userId` | UUID | Có | `sub` của Keycloak |
| `email` | string | Có | Chữ thường |
| `fullName` | string | Có | |
| `displayName` | string | Có | |
| `registeredAt` | date-time | Có | |

```json
{
  "messageId": "00000000-0000-4000-8000-000000000101",
  "eventType": "user.registered",
  "occurredAt": "2026-12-13T02:00:00Z",
  "userId": "22222222-2222-4222-8222-222222222222",
  "email": "minh@example.com",
  "fullName": "Trần Văn Minh",
  "displayName": "Minh",
  "registeredAt": "2026-12-13T02:00:00Z"
}
```

---

## team-service

### team.member-invited

| Mục | Nội dung |
|---|---|
| Producer | team-service, UC-TEAM-02: mỗi lời mời email một message. Gửi lại lời mời (`/resend`) cũng phát, `resend = true` |
| Consumer | notification-service: email `TEAM_INVITED` luôn gửi (không tắt được); thông báo trong app nếu email đã có trong `user_directory` |
| Key | `teamId` |
| Điều kiện phát | Lời mời `PENDING` được tạo hoặc gia hạn |

| Trường | Kiểu | Bắt buộc | Mô tả |
|---|---|---|---|
| `teamId` | UUID | Có | |
| `teamName` | string | Có | |
| `invitationId` | UUID | Có | |
| `email` | string | Có | Email được mời |
| `invitedBy` | UUID | Có | |
| `invitedByName` | string | Có | Tên hiển thị người mời |
| `expiresAt` | date-time | Có | |
| `resend` | boolean | Có | |

```json
{
  "messageId": "00000000-0000-4000-8000-000000000201",
  "eventType": "team.member-invited",
  "occurredAt": "2026-12-13T02:10:00Z",
  "teamId": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
  "teamName": "Nhóm đồ án MeetMate",
  "invitationId": "ffffffff-ffff-4fff-8fff-ffffffffffff",
  "email": "ha@example.com",
  "invitedBy": "11111111-1111-4111-8111-111111111111",
  "invitedByName": "Lan",
  "expiresAt": "2026-12-20T02:10:00Z",
  "resend": false
}
```

### team.member-joined

| Mục | Nội dung |
|---|---|
| Producer | team-service, UC-TEAM-03 (chấp nhận lời mời hoặc nhập mã mời) |
| Consumer | notification-service: `TEAM_MEMBER_JOINED` cho trưởng nhóm |
| Key | `teamId` |
| Điều kiện phát | Bản ghi `team_members` mới được tạo |

| Trường | Kiểu | Bắt buộc | Mô tả |
|---|---|---|---|
| `teamId` | UUID | Có | |
| `teamName` | string | Có | |
| `userId` | UUID | Có | Người vừa tham gia |
| `displayName` | string | Có | |
| `joinedVia` | enum | Có | `INVITATION`, `INVITE_CODE`, `CREATOR` (người tạo nhóm) |
| `invitationId` | UUID | Không | Có khi `joinedVia = INVITATION` |
| `ownerId` | UUID | Có | Trưởng nhóm lúc phát |

```json
{
  "messageId": "00000000-0000-4000-8000-000000000202",
  "eventType": "team.member-joined",
  "occurredAt": "2026-12-13T03:00:00Z",
  "teamId": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
  "teamName": "Nhóm đồ án MeetMate",
  "userId": "33333333-3333-4333-8333-333333333333",
  "displayName": "Hà",
  "joinedVia": "INVITATION",
  "invitationId": "ffffffff-ffff-4fff-8fff-ffffffffffff",
  "ownerId": "11111111-1111-4111-8111-111111111111"
}
```

### team.member-removed

| Mục | Nội dung |
|---|---|
| Producer | team-service, UC-TEAM-04 (trưởng nhóm hoặc phó nhóm xóa) và UC-TEAM-05 (thành viên rời) |
| Consumer | meeting-service: chuyển người đó sang `REMOVED` ở mọi cuộc họp `SCHEDULED`, `LIVE`, `PAUSED` của nhóm, phát `participant.left` lý do `REMOVED` cho cuộc họp đang diễn ra. Người đó là chủ trì thì cuộc họp `SCHEDULED` bị hủy (phát `meeting.cancelled`), cuộc họp `LIVE`, `PAUSED` kết thúc với lý do `HOST_REMOVED` (phát `meeting.ended`). task-service: bỏ người phụ trách ở các việc `OPEN`, `IN_PROGRESS` của người đó trong nhóm, ghi lịch sử, phát `task.assigned` cho từng việc và một `tasks.unassigned`. notification-service: `TEAM_MEMBER_REMOVED` cho người bị xóa (không gửi khi `reason = LEFT`) |
| Key | `teamId` |
| Điều kiện phát | Bản ghi `team_members` bị xóa |

| Trường | Kiểu | Bắt buộc | Mô tả |
|---|---|---|---|
| `teamId` | UUID | Có | |
| `teamName` | string | Có | |
| `userId` | UUID | Có | Người bị xóa hoặc rời |
| `reason` | enum | Có | `REMOVED_BY_OWNER` (cả khi phó nhóm xóa, xem `removedBy`), `LEFT` |
| `removedBy` | UUID | Có | Bằng `userId` khi `LEFT` |
| `ownerId` | UUID | Có | |

```json
{
  "messageId": "00000000-0000-4000-8000-000000000203",
  "eventType": "team.member-removed",
  "occurredAt": "2026-12-14T08:00:00Z",
  "teamId": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
  "teamName": "Nhóm đồ án MeetMate",
  "userId": "33333333-3333-4333-8333-333333333333",
  "reason": "REMOVED_BY_OWNER",
  "removedBy": "11111111-1111-4111-8111-111111111111",
  "ownerId": "11111111-1111-4111-8111-111111111111"
}
```

---

## meeting-service

Các topic của cuộc họp có key `meetingId`, nên mọi sự kiện của một cuộc họp trong cùng topic đến đúng thứ tự. Mỗi sự kiện vòng đời mang `meetingVersion` (cột `version` của `meetings` sau thay đổi) để consumer nghe nhiều topic bỏ được bản cũ.

Trường dùng chung `participants[]` trong `meeting.started` và `meeting.ended`:

| Trường | Kiểu | Mô tả |
|---|---|---|
| `userId` | UUID | |
| `displayName` | string | Tên lúc phát, AI dùng để nhận người nói và người được giao việc |
| `role` | enum | `HOST`, `PARTICIPANT` |
| `status` | enum | `INVITED`, `JOINED`, `LEFT`, `REMOVED` |
| `sendsAudio` | boolean | Máy người này gửi audio theo chế độ thu âm |

### meeting.scheduled

| Mục | Nội dung |
|---|---|
| Producer | meeting-service, UC-MEET-01 |
| Consumer | notification-service: `MEETING_SCHEDULED` và email mời họp cho người được mời (trừ chủ trì); đặt lịch nhắc `MEETING_REMINDER` 15 phút trước `scheduledStartAt` |
| Điều kiện phát | Cuộc họp `SCHEDULED` được tạo. Cuộc họp nhập (`IMPORT`) không phát topic này |

| Trường | Kiểu | Bắt buộc | Mô tả |
|---|---|---|---|
| `meetingId` | UUID | Có | |
| `meetingVersion` | integer | Có | |
| `teamId` | UUID | Có | |
| `teamName` | string | Có | |
| `title` | string | Có | |
| `hostId` | UUID | Có | |
| `hostName` | string | Có | |
| `scheduledStartAt` | date-time | Có | |
| `expectedDurationMinutes` | integer | Có | |
| `timezone` | string | Có | Múi giờ nhóm để hiện giờ trong email |
| `inviteeIds` | UUID[] | Có | Gồm cả chủ trì |
| `captureMode` | enum | Có | `PER_DEVICE`, `HOST_LOOPBACK`, `ROOM` |
| `focusEnabled` | boolean | Có | |
| `termsVersion` | integer | Có | |
| `externalMeetingUrl` | string | Không | |
| `startImmediately` | boolean | Có | true khi "Họp ngay"; notification không đặt lịch nhắc |

```json
{
  "messageId": "00000000-0000-4000-8000-000000000301",
  "eventType": "meeting.scheduled",
  "occurredAt": "2026-12-13T04:00:00Z",
  "meetingId": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
  "meetingVersion": 1,
  "teamId": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
  "teamName": "Nhóm đồ án MeetMate",
  "title": "Họp sprint 3",
  "hostId": "11111111-1111-4111-8111-111111111111",
  "hostName": "Lan",
  "scheduledStartAt": "2026-12-15T02:00:00Z",
  "expectedDurationMinutes": 60,
  "timezone": "Asia/Ho_Chi_Minh",
  "inviteeIds": [
    "11111111-1111-4111-8111-111111111111",
    "22222222-2222-4222-8222-222222222222",
    "33333333-3333-4333-8333-333333333333"
  ],
  "captureMode": "PER_DEVICE",
  "focusEnabled": true,
  "termsVersion": 1,
  "externalMeetingUrl": "https://meet.google.com/abc-defg-hij",
  "startImmediately": false
}
```

### meeting.updated

| Mục | Nội dung |
|---|---|
| Producer | meeting-service, UC-MEET-02 (sửa), UC-TEAM-04 qua `team.member-removed` (bỏ người khỏi cuộc họp `SCHEDULED`) |
| Consumer | notification-service: `MEETING_UPDATED` cho người được mời; email khi đổi giờ; `MEETING_SCHEDULED` cho người mới được thêm; `MEETING_CANCELLED` cho người bị bỏ; dời lịch nhắc nếu đổi giờ |
| Điều kiện phát | Cuộc họp `SCHEDULED` đổi ít nhất một trường |

| Trường | Kiểu | Bắt buộc | Mô tả |
|---|---|---|---|
| `meetingId`, `meetingVersion`, `teamId`, `teamName`, `title`, `hostId`, `timezone` | | Có | Như `meeting.scheduled`, giá trị sau khi sửa |
| `changedFields` | string[] | Có | Trong `title`, `description`, `scheduledStartAt`, `expectedDurationMinutes`, `agenda`, `inviteeIds`, `captureMode`, `callMode`, `focusPolicy`, `externalMeetingUrl` |
| `scheduledStartAt` | date-time | Có | |
| `previousScheduledStartAt` | date-time | Không | Có khi đổi giờ |
| `inviteeIds` | UUID[] | Có | Danh sách sau khi sửa |
| `addedInviteeIds` | UUID[] | Có | Rỗng nếu không thêm |
| `removedInviteeIds` | UUID[] | Có | Rỗng nếu không bỏ |
| `termsVersion` | integer | Có | |
| `termsChanged` | boolean | Có | true thì người được mời phải đồng ý lại (BR-MEET-05) |
| `updatedBy` | UUID | Không | null khi hệ thống bỏ người do rời nhóm |

```json
{
  "messageId": "00000000-0000-4000-8000-000000000302",
  "eventType": "meeting.updated",
  "occurredAt": "2026-12-14T01:00:00Z",
  "meetingId": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
  "meetingVersion": 2,
  "teamId": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
  "teamName": "Nhóm đồ án MeetMate",
  "title": "Họp sprint 3",
  "hostId": "11111111-1111-4111-8111-111111111111",
  "timezone": "Asia/Ho_Chi_Minh",
  "changedFields": ["scheduledStartAt", "focusPolicy"],
  "scheduledStartAt": "2026-12-15T03:00:00Z",
  "previousScheduledStartAt": "2026-12-15T02:00:00Z",
  "inviteeIds": [
    "11111111-1111-4111-8111-111111111111",
    "22222222-2222-4222-8222-222222222222",
    "33333333-3333-4333-8333-333333333333"
  ],
  "addedInviteeIds": [],
  "removedInviteeIds": [],
  "termsVersion": 2,
  "termsChanged": true,
  "updatedBy": "11111111-1111-4111-8111-111111111111"
}
```

### meeting.cancelled

| Mục | Nội dung |
|---|---|
| Producer | meeting-service, UC-MEET-02 A1; `team.member-removed` khi chủ trì rời nhóm (`cancelledBy` là `removedBy`, `reason` null) |
| Consumer | notification-service: `MEETING_CANCELLED` và email cho người được mời; hủy lịch nhắc |
| Điều kiện phát | `SCHEDULED` sang `CANCELLED` |

| Trường | Kiểu | Bắt buộc | Mô tả |
|---|---|---|---|
| `meetingId`, `meetingVersion`, `teamId`, `teamName`, `title`, `hostId`, `timezone` | | Có | |
| `scheduledStartAt` | date-time | Có | |
| `inviteeIds` | UUID[] | Có | |
| `reason` | string | Không | Tối đa 500 ký tự |
| `cancelledBy` | UUID | Có | |

```json
{
  "messageId": "00000000-0000-4000-8000-000000000303",
  "eventType": "meeting.cancelled",
  "occurredAt": "2026-12-14T05:00:00Z",
  "meetingId": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
  "meetingVersion": 3,
  "teamId": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
  "teamName": "Nhóm đồ án MeetMate",
  "title": "Họp sprint 3",
  "hostId": "11111111-1111-4111-8111-111111111111",
  "timezone": "Asia/Ho_Chi_Minh",
  "scheduledStartAt": "2026-12-15T03:00:00Z",
  "inviteeIds": [
    "11111111-1111-4111-8111-111111111111",
    "22222222-2222-4222-8222-222222222222"
  ],
  "reason": "Dời sang tuần sau",
  "cancelledBy": "11111111-1111-4111-8111-111111111111"
}
```

### meeting.started

| Mục | Nội dung |
|---|---|
| Producer | meeting-service, UC-MEET-06 |
| Consumer | ai-service: tạo bản ghi luồng, sẵn sàng nhận audio. focus-service: lưu `meeting_focus_policies`, tính ngưỡng theo mức từ cấu hình admin hiện tại rồi khóa. notification-service: đẩy `/topic/meetings/{id}/state`, `MEETING_STARTED` cho người được mời chưa vào phòng |
| Điều kiện phát | `SCHEDULED` sang `LIVE` |

| Trường | Kiểu | Bắt buộc | Mô tả |
|---|---|---|---|
| `meetingId`, `meetingVersion`, `teamId`, `title`, `hostId`, `timezone` | | Có | |
| `startedAt` | date-time | Có | Mốc 0 của mọi `*Ms` |
| `autoEndAt` | date-time | Có | `startedAt` cộng 4 giờ (V07) |
| `captureMode` | enum | Có | |
| `llmMode` | enum | Có | `EXTERNAL_API`, `INTERNAL`, giá trị đã chụp |
| `focusPolicy` | object | Có | `enabled`, `level` (`LIGHT`, `MEDIUM`, `STRICT`), `cameraEnabled`, `appExceptions` (khóa mục danh mục) |
| `participants` | object[] | Có | Xem bảng `participants[]` ở trên |

```json
{
  "messageId": "00000000-0000-4000-8000-000000000304",
  "eventType": "meeting.started",
  "occurredAt": "2026-12-15T02:58:00Z",
  "meetingId": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
  "meetingVersion": 3,
  "teamId": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
  "title": "Họp sprint 3",
  "hostId": "11111111-1111-4111-8111-111111111111",
  "timezone": "Asia/Ho_Chi_Minh",
  "startedAt": "2026-12-15T02:58:00Z",
  "autoEndAt": "2026-12-15T06:58:00Z",
  "captureMode": "PER_DEVICE",
  "llmMode": "EXTERNAL_API",
  "focusPolicy": {
    "enabled": true,
    "level": "MEDIUM",
    "cameraEnabled": false,
    "appExceptions": ["figma"]
  },
  "participants": [
    { "userId": "11111111-1111-4111-8111-111111111111", "displayName": "Lan", "role": "HOST", "status": "JOINED", "sendsAudio": true },
    { "userId": "22222222-2222-4222-8222-222222222222", "displayName": "Minh", "role": "PARTICIPANT", "status": "JOINED", "sendsAudio": true },
    { "userId": "33333333-3333-4333-8333-333333333333", "displayName": "Hà", "role": "PARTICIPANT", "status": "INVITED", "sendsAudio": true }
  ]
}
```

### meeting.paused, meeting.resumed

| Mục | Nội dung |
|---|---|
| Producer | meeting-service, UC-MEET-07 |
| Consumer | ai-service: ghi mốc; bỏ khung audio có `capturedAtMs` trong khoảng tạm dừng. notification-service: đẩy `/topic/meetings/{id}/state` |
| Điều kiện phát | `LIVE` sang `PAUSED` (`meeting.paused`), `PAUSED` sang `LIVE` (`meeting.resumed`) |

| Trường | Kiểu | Bắt buộc | Mô tả |
|---|---|---|---|
| `meetingId` | UUID | Có | |
| `meetingVersion` | integer | Có | |
| `offsetMs` | integer | Có | Mốc tạm dừng hoặc tiếp tục, mili giây từ `startedAt` |
| `changedBy` | UUID | Có | Chủ trì |

```json
{
  "messageId": "00000000-0000-4000-8000-000000000305",
  "eventType": "meeting.paused",
  "occurredAt": "2026-12-15T03:20:00Z",
  "meetingId": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
  "meetingVersion": 4,
  "offsetMs": 1320000,
  "changedBy": "11111111-1111-4111-8111-111111111111"
}
```

```json
{
  "messageId": "00000000-0000-4000-8000-000000000310",
  "eventType": "meeting.resumed",
  "occurredAt": "2026-12-15T03:23:00Z",
  "meetingId": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
  "meetingVersion": 5,
  "offsetMs": 1500000,
  "changedBy": "11111111-1111-4111-8111-111111111111"
}
```

### meeting.ended

| Mục | Nội dung |
|---|---|
| Producer | meeting-service, UC-MEET-09 (chủ trì kết thúc hoặc tự kết thúc theo V07), UC-MEET-10 (tạo cuộc họp nhập), `team.member-removed` (chủ trì rời nhóm, lý do `HOST_REMOVED`) |
| Consumer | ai-service: tạo `processing_jobs` theo `meetingId` (đã có thì bỏ qua), chạy UC-SUM-01 và UC-TASK-01. focus-service: đóng phiên và cảnh báo còn mở bằng `endedAt`, tổng hợp báo cáo (bỏ qua nếu `focusPolicy.enabled = false`). notification-service: đẩy trạng thái `ENDED` |
| Điều kiện phát | `LIVE` hoặc `PAUSED` sang `ENDED`; hoặc tạo cuộc họp `IMPORT` |

| Trường | Kiểu | Bắt buộc | Mô tả |
|---|---|---|---|
| `meetingId`, `meetingVersion`, `teamId`, `title`, `hostId`, `timezone` | | Có | |
| `captureMode` | enum | Có | Thêm `IMPORT` |
| `llmMode` | enum | Có | Giá trị đã chụp (BR-SUM-06) |
| `startedAt` | date-time | Có | Với `IMPORT` là thời điểm cuộc họp thật diễn ra |
| `endedAt` | date-time | Có | Với `IMPORT` là `startedAt` cộng thời lượng file, không quá lúc tạo cuộc họp |
| `endReason` | enum | Có | `HOST_ENDED`, `MAX_DURATION`, `IMPORTED`, `HOST_REMOVED` (chủ trì rời nhóm khi cuộc họp đang diễn ra) |
| `audioRetentionDays` | integer | Không | 0 đến 30 ngày, chốt lúc bắt đầu họp. Sự kiện cũ và IMPORT có thể thiếu, AI dùng chính sách hiện tại. 0 nghĩa là xóa sau khi job hoàn tất. |
| `transcriptRetentionDays` | integer | Có | Đã chụp (C13) |
| `agenda` | string[] | Có | Rỗng nếu không có |
| `participants` | object[] | Có | Trạng thái sau khi chuyển `JOINED` sang `LEFT` |
| `bookmarks` | object[] | Có | `bookmarkId`, `offsetMs`, `note`, `createdBy` |
| `pauses` | object[] | Có | `pausedAtMs`, `resumedAtMs` (null nếu kết thúc khi đang tạm dừng) |
| `focusPolicy` | object | Có | Như `meeting.started`; `enabled = false` với `IMPORT` |
| `recordingId` | UUID | Không | Chỉ có với `IMPORT` |

```json
{
  "messageId": "00000000-0000-4000-8000-000000000306",
  "eventType": "meeting.ended",
  "occurredAt": "2026-12-15T04:00:00Z",
  "meetingId": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
  "meetingVersion": 6,
  "teamId": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
  "title": "Họp sprint 3",
  "hostId": "11111111-1111-4111-8111-111111111111",
  "timezone": "Asia/Ho_Chi_Minh",
  "captureMode": "PER_DEVICE",
  "llmMode": "EXTERNAL_API",
  "startedAt": "2026-12-15T02:58:00Z",
  "endedAt": "2026-12-15T04:00:00Z",
  "endReason": "HOST_ENDED",
  "audioRetentionDays": 7,
  "transcriptRetentionDays": 90,
  "agenda": ["Demo tính năng phiên âm", "Phân việc sprint 4"],
  "participants": [
    { "userId": "11111111-1111-4111-8111-111111111111", "displayName": "Lan", "role": "HOST", "status": "LEFT", "sendsAudio": true },
    { "userId": "22222222-2222-4222-8222-222222222222", "displayName": "Minh", "role": "PARTICIPANT", "status": "LEFT", "sendsAudio": true },
    { "userId": "33333333-3333-4333-8333-333333333333", "displayName": "Hà", "role": "PARTICIPANT", "status": "LEFT", "sendsAudio": true }
  ],
  "bookmarks": [
    { "bookmarkId": "99999999-9999-4999-8999-999999999991", "offsetMs": 1800000, "note": "Chốt deadline demo", "createdBy": "22222222-2222-4222-8222-222222222222" }
  ],
  "pauses": [
    { "pausedAtMs": 1320000, "resumedAtMs": 1500000 }
  ],
  "focusPolicy": {
    "enabled": true,
    "level": "MEDIUM",
    "cameraEnabled": false,
    "appExceptions": ["figma"]
  },
  "recordingId": null
}
```

### participant.joined

| Mục | Nội dung |
|---|---|
| Producer | meeting-service, UC-MEET-05 |
| Consumer | notification-service: đẩy `/topic/meetings/{id}/state` kind `PARTICIPANT_JOINED` |
| Điều kiện phát | Người tham gia chuyển sang `JOINED` (vào lần đầu hoặc vào lại). Gọi `/join` khi đã `JOINED` không phát |

| Trường | Kiểu | Bắt buộc | Mô tả |
|---|---|---|---|
| `meetingId` | UUID | Có | |
| `userId` | UUID | Có | |
| `displayName` | string | Có | |
| `meetingStatus` | enum | Có | `SCHEDULED`, `LIVE`, `PAUSED` |

```json
{
  "messageId": "00000000-0000-4000-8000-000000000307",
  "eventType": "participant.joined",
  "occurredAt": "2026-12-15T02:55:00Z",
  "meetingId": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
  "userId": "22222222-2222-4222-8222-222222222222",
  "displayName": "Minh",
  "meetingStatus": "SCHEDULED"
}
```

### participant.left

| Mục | Nội dung |
|---|---|
| Producer | meeting-service: UC-MEET-05 A3 (rời phòng), A4 (quá 2 phút không heartbeat), `team.member-removed` (bị bỏ khỏi cuộc họp đang diễn ra). Khi cuộc họp kết thúc, meeting-service không phát topic này cho từng người, `meeting.ended` đã đủ |
| Consumer | ai-service: đóng `/ws/audio` của người đó với mã 4403 khi `reason = REMOVED`. focus-service: đóng phiên giám sát đang mở của người đó, đóng cảnh báo mở bằng `occurredAt`; bỏ qua khi người đó đã vào lại và mở phiên sau `occurredAt`. notification-service: đẩy `/topic/meetings/{id}/state` kind `PARTICIPANT_LEFT` |
| Điều kiện phát | `JOINED` sang `LEFT`, hoặc sang `REMOVED` khi cuộc họp chưa kết thúc |

| Trường | Kiểu | Bắt buộc | Mô tả |
|---|---|---|---|
| `meetingId` | UUID | Có | |
| `userId` | UUID | Có | |
| `reason` | enum | Có | `LEFT`, `CONNECTION_TIMEOUT`, `REMOVED` |
| `meetingStatus` | enum | Có | |

```json
{
  "messageId": "00000000-0000-4000-8000-000000000308",
  "eventType": "participant.left",
  "occurredAt": "2026-12-15T03:40:00Z",
  "meetingId": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
  "userId": "33333333-3333-4333-8333-333333333333",
  "reason": "CONNECTION_TIMEOUT",
  "meetingStatus": "LIVE"
}
```

### participant.media-changed

| Mục | Nội dung |
|---|---|
| Producer | meeting-service, UC-MEET-05 A6 |
| Consumer | notification-service: đẩy `/topic/meetings/{id}/state` kind `PARTICIPANT_MEDIA_CHANGED`; desktop tải lại danh sách người |
| Điều kiện phát | Heartbeat của người đang `JOINED` mang `micOn` hoặc `cameraOn` khác bản đang lưu. Vào, rời phòng làm cả hai về `false` thì không phát, `participant.joined`, `participant.left` đã đủ |

| Trường | Kiểu | Bắt buộc | Mô tả |
|---|---|---|---|
| `meetingId` | UUID | Có | |
| `userId` | UUID | Có | |
| `micOn` | boolean | Có | MeetMate đang gửi audio từ máy người đó |
| `cameraOn` | boolean | Có | MeetMate đang mở camera để giám sát. Không cho biết người đó có đang mất tập trung không (C06) |
| `meetingStatus` | enum | Có | `SCHEDULED`, `LIVE`, `PAUSED` |

```json
{
  "messageId": "00000000-0000-4000-8000-000000000331",
  "eventType": "participant.media-changed",
  "occurredAt": "2026-12-15T03:05:00Z",
  "meetingId": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
  "userId": "22222222-2222-4222-8222-222222222222",
  "micOn": false,
  "cameraOn": true,
  "meetingStatus": "LIVE"
}
```

### minutes.published

| Mục | Nội dung |
|---|---|
| Producer | meeting-service, UC-SUM-05 (phát hành lần đầu và phát hành lại) |
| Consumer | notification-service: `MINUTES_PUBLISHED` trong app và email cho mọi thành viên nhóm. Email chỉ có tóm tắt chung và quyết định (BR-NOTI-03) |
| Điều kiện phát | Biên bản `DRAFT` sang `PUBLISHED` |

| Trường | Kiểu | Bắt buộc | Mô tả |
|---|---|---|---|
| `meetingId` | UUID | Có | |
| `teamId` | UUID | Có | Người nhận lấy từ team-service `GET /internal/teams/{teamId}/members` |
| `teamName` | string | Có | |
| `title` | string | Có | |
| `timezone` | string | Có | |
| `startedAt` | date-time | Có | |
| `versionNumber` | integer | Có | Phiên bản được phát hành |
| `republished` | boolean | Có | true thì thông báo ghi "Biên bản đã được cập nhật" |
| `publishedBy` | UUID | Có | |
| `overview` | string | Có | |
| `decisions` | string[] | Có | Chỉ văn bản, không có bằng chứng |
| `aiGenerated` | boolean | Có | Phiên bản chưa được chủ trì sửa; email gắn nhãn "Do AI tạo" |

```json
{
  "messageId": "00000000-0000-4000-8000-000000000309",
  "eventType": "minutes.published",
  "occurredAt": "2026-12-15T09:00:00Z",
  "meetingId": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
  "teamId": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
  "teamName": "Nhóm đồ án MeetMate",
  "title": "Họp sprint 3",
  "timezone": "Asia/Ho_Chi_Minh",
  "startedAt": "2026-12-15T02:58:00Z",
  "versionNumber": 2,
  "republished": false,
  "publishedBy": "11111111-1111-4111-8111-111111111111",
  "overview": "Nhóm demo phần phiên âm trực tiếp và phân việc cho sprint 4.",
  "decisions": ["Demo với giảng viên vào thứ Sáu ngày 18/12", "Minh phụ trách màn hình biên bản"],
  "aiGenerated": false
}
```

---

## ai-service

### transcript.segment-finalized

| Mục | Nội dung |
|---|---|
| Producer | ai-service, UC-TRANS-01 bước 7 |
| Consumer | notification-service: đẩy nguyên đoạn lên `/topic/meetings/{id}/transcript`, không lưu |
| Điều kiện phát | Một đoạn được chốt và không bị đánh dấu `DUPLICATE`. Đoạn phiên âm bù sau họp (UC-TRANS-01 A7) không phát |

| Trường | Kiểu | Bắt buộc | Mô tả |
|---|---|---|---|
| `meetingId` | UUID | Có | |
| `segmentId` | UUID | Có | |
| `startMs`, `endMs` | integer | Có | |
| `speakerKey` | string | Có | `user:<uuid>`, `label:SPEAKER_n` |
| `speakerName` | string | Có | Tên hiển thị hoặc "Người nói n" |
| `text` | string | Có | Không log (P13) |
| `confidence` | number | Có | 0 đến 1 |

```json
{
  "messageId": "00000000-0000-4000-8000-000000000401",
  "eventType": "transcript.segment-finalized",
  "occurredAt": "2026-12-15T03:28:05Z",
  "meetingId": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
  "segmentId": "eeeeeeee-eeee-4eee-8eee-eeeeeeeeeee1",
  "startMs": 1800000,
  "endMs": 1806500,
  "speakerKey": "user:11111111-1111-4111-8111-111111111111",
  "speakerName": "Lan",
  "text": "Mình chốt demo với thầy vào thứ Sáu tuần này nhé.",
  "confidence": 0.93
}
```

### processing.progressed

| Mục | Nội dung |
|---|---|
| Producer | ai-service, mỗi lần job đổi trạng thái (UC-SUM-01, UC-SUM-04), gồm cả `COMPLETED` |
| Consumer | meeting-service: cập nhật `processingStatus` của cuộc họp, bỏ message có `sequence` nhỏ hơn bản đã lưu. notification-service: đẩy `/topic/meetings/{id}/state` kind `PROCESSING_CHANGED` |
| Điều kiện phát | Job chuyển sang `PENDING`, `TRANSCRIBING`, `SUMMARIZING`, `EXTRACTING`, `COMPLETED`. Chuyển sang `FAILED` phát `processing.failed` thay vì topic này |

| Trường | Kiểu | Bắt buộc | Mô tả |
|---|---|---|---|
| `meetingId` | UUID | Có | |
| `jobId` | UUID | Có | |
| `status` | enum | Có | |
| `sequence` | integer | Có | Tăng mỗi lần job đổi trạng thái, kể cả qua các lần tạo lại |
| `reprocessCount` | integer | Có | 0 với lần chạy đầu |

```json
{
  "messageId": "00000000-0000-4000-8000-000000000402",
  "eventType": "processing.progressed",
  "occurredAt": "2026-12-15T04:01:30Z",
  "meetingId": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
  "jobId": "88888888-8888-4888-8888-888888888881",
  "status": "SUMMARIZING",
  "sequence": 2,
  "reprocessCount": 0
}
```

### summary.generated

| Mục | Nội dung |
|---|---|
| Producer | ai-service, UC-SUM-01 bước 7 và UC-SUM-04 |
| Consumer | meeting-service: lần đầu tạo `minutes` `DRAFT` phiên bản 1 nguồn `AI`; lần sau thêm phiên bản mới, không đổi trạng thái `PUBLISHED` (UC-SUM-04 bước 4). Dedup thêm theo `(meetingId, generation)`. notification-service: `MINUTES_DRAFT_READY` cho chủ trì |
| Điều kiện phát | LLM trả JSON hợp schema, đã loại ý không có bằng chứng (BR-SUM-01). Biên bản rỗng do thiếu nội dung không đi qua topic này mà qua `processing.failed` lý do `INSUFFICIENT_CONTENT` |

| Trường | Kiểu | Bắt buộc | Mô tả |
|---|---|---|---|
| `meetingId` | UUID | Có | |
| `jobId` | UUID | Có | |
| `hostId` | UUID | Có | Người nhận thông báo |
| `generation` | integer | Có | 1 với lần đầu, tăng mỗi lần tạo lại |
| `llmMode` | enum | Có | |
| `promptVersion` | string | Có | Ví dụ `summary-v1` |
| `content` | object | Có | Cùng hình `MinutesContent` trong OpenAPI meeting-service, trừ `actionItemIds` |
| `droppedItemCount` | integer | Có | Số ý bị loại vì thiếu bằng chứng, để đánh giá prompt |

```json
{
  "messageId": "00000000-0000-4000-8000-000000000403",
  "eventType": "summary.generated",
  "occurredAt": "2026-12-15T04:03:10Z",
  "meetingId": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
  "jobId": "88888888-8888-4888-8888-888888888881",
  "hostId": "11111111-1111-4111-8111-111111111111",
  "generation": 1,
  "llmMode": "EXTERNAL_API",
  "promptVersion": "summary-v1",
  "content": {
    "overview": "Nhóm demo phần phiên âm trực tiếp và phân việc cho sprint 4.",
    "topics": [
      {
        "title": "Demo phiên âm trực tiếp",
        "points": [
          { "text": "Phiên âm hiện đúng người nói ở chế độ mỗi máy một mic", "evidence": ["eeeeeeee-eeee-4eee-8eee-eeeeeeeeeee2"] }
        ],
        "evidence": ["eeeeeeee-eeee-4eee-8eee-eeeeeeeeeee2"]
      }
    ],
    "decisions": [
      { "text": "Demo với giảng viên vào thứ Sáu ngày 18/12", "evidence": ["eeeeeeee-eeee-4eee-8eee-eeeeeeeeeee1"] }
    ],
    "openIssues": [
      { "text": "Chưa chọn máy GPU chung cho buổi demo", "mentionedUserIds": [] }
    ]
  },
  "droppedItemCount": 1
}
```

### actionitems.extracted

| Mục | Nội dung |
|---|---|
| Producer | ai-service, UC-TASK-01 bước 4; UC-SUM-04 A1 khi trích xuất lại |
| Consumer | task-service: tạo việc `SUGGESTED` và `task_sources`, kiểm người phụ trách gợi ý còn trong nhóm. Nếu `replaceSuggested = true` thì xóa các việc còn `SUGGESTED` của cuộc họp trước khi tạo (UC-TASK-01 A3). Sau đó phát `tasks.suggested` |
| Điều kiện phát | Trích xuất xong, kể cả khi danh sách rỗng (UC-TASK-01 A1) |

| Trường | Kiểu | Bắt buộc | Mô tả |
|---|---|---|---|
| `meetingId` | UUID | Có | |
| `teamId` | UUID | Có | |
| `hostId` | UUID | Có | |
| `meetingTitle` | string | Có | |
| `meetingStartedAt` | date-time | Có | |
| `jobId` | UUID | Có | |
| `generation` | integer | Có | |
| `replaceSuggested` | boolean | Có | false với lần đầu |
| `promptVersion` | string | Có | |
| `items` | object[] | Có | Tối đa 30 |

Trường của `items[]`:

| Trường | Kiểu | Bắt buộc | Mô tả |
|---|---|---|---|
| `itemKey` | string | Có | Duy nhất trong message, để task-service idempotent theo `(meetingId, generation, itemKey)` |
| `title` | string | Có | 3 đến 200 ký tự |
| `description` | string | Không | Tối đa 2000 ký tự |
| `suggestedAssigneeId` | UUID | Không | null nếu không khớp hoặc khớp nhiều người |
| `suggestedAssigneeName` | string | Không | Tên như được nhắc trong phiên âm |
| `dueAt` | date-time | Không | Đã quy về ngày tuyệt đối theo múi giờ nhóm |
| `originalDueText` | string | Không | Câu gốc khi không quy được |
| `priority` | enum | Có | `LOW`, `MEDIUM`, `HIGH` |
| `segmentIds` | UUID[] | Có | Ít nhất một |
| `quote` | string | Có | Trích nguyên văn, có trong một đoạn ở `segmentIds` |
| `speakerName` | string | Có | |
| `startMs` | integer | Có | |
| `confidence` | number | Có | 0 đến 1 |

```json
{
  "messageId": "00000000-0000-4000-8000-000000000404",
  "eventType": "actionitems.extracted",
  "occurredAt": "2026-12-15T04:04:00Z",
  "meetingId": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
  "teamId": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
  "hostId": "11111111-1111-4111-8111-111111111111",
  "meetingTitle": "Họp sprint 3",
  "meetingStartedAt": "2026-12-15T02:58:00Z",
  "jobId": "88888888-8888-4888-8888-888888888881",
  "generation": 1,
  "replaceSuggested": false,
  "promptVersion": "extraction-v1",
  "items": [
    {
      "itemKey": "item-1",
      "title": "Hoàn thiện màn hình biên bản",
      "description": "Thêm nút phát hành và nhãn Do AI tạo",
      "suggestedAssigneeId": "22222222-2222-4222-8222-222222222222",
      "suggestedAssigneeName": "Minh",
      "dueAt": "2026-12-17T10:00:00Z",
      "originalDueText": "trước thứ Năm",
      "priority": "HIGH",
      "segmentIds": ["eeeeeeee-eeee-4eee-8eee-eeeeeeeeeee2"],
      "quote": "Minh làm nốt màn hình biên bản trước thứ Năm nhé",
      "speakerName": "Lan",
      "startMs": 2100000,
      "confidence": 0.86
    }
  ]
}
```

### processing.failed

| Mục | Nội dung |
|---|---|
| Producer | ai-service, UC-SUM-01 A2, E1 đến E3; UC-TASK-01 E1 |
| Consumer | meeting-service: `processingStatus = FAILED` kèm lý do; với `INSUFFICIENT_CONTENT` tạo biên bản `DRAFT` rỗng (UC-SUM-01 A2). notification-service: `PROCESSING_FAILED` cho chủ trì, và đẩy `/topic/meetings/{id}/state` kind `PROCESSING_CHANGED` với `processingStatus = FAILED` |
| Điều kiện phát | Job chuyển `FAILED`. Với `EXTRACTION_FAILED`, biên bản đã có vẫn giữ |

| Trường | Kiểu | Bắt buộc | Mô tả |
|---|---|---|---|
| `meetingId` | UUID | Có | |
| `jobId` | UUID | Có | |
| `hostId` | UUID | Có | |
| `stage` | enum | Có | `TRANSCRIBING`, `SUMMARIZING`, `EXTRACTING` |
| `reason` | enum | Có | `INSUFFICIENT_CONTENT`, `LLM_UNAVAILABLE`, `LLM_MODE_UNAVAILABLE`, `TRANSCRIPTION_FAILED`, `EXTRACTION_FAILED` |
| `attempts` | integer | Có | Số lần đã thử của bước lỗi |
| `sequence` | integer | Có | Cùng dãy với `processing.progressed` |
| `retryable` | boolean | Có | true thì desktop hiện nút "Tạo lại" |

```json
{
  "messageId": "00000000-0000-4000-8000-000000000405",
  "eventType": "processing.failed",
  "occurredAt": "2026-12-15T04:06:00Z",
  "meetingId": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
  "jobId": "88888888-8888-4888-8888-888888888881",
  "hostId": "11111111-1111-4111-8111-111111111111",
  "stage": "SUMMARIZING",
  "reason": "LLM_UNAVAILABLE",
  "attempts": 3,
  "sequence": 3,
  "retryable": true
}
```

---

## task-service

Các topic của một công việc có key `taskId`. Mỗi message mang `taskVersion` (cột `version` sau thay đổi).

Trường dùng chung để notification-service chọn người nhận, có trong `task.assigned`, `task.status-changed`, `task.due-soon`, `task.overdue`:

| Trường | Kiểu | Mô tả |
|---|---|---|
| `taskId` | UUID | |
| `taskVersion` | integer | |
| `teamId` | UUID | |
| `title` | string | |
| `dueAt` | date-time hoặc null | |
| `meetingId` | UUID hoặc null | Cuộc họp nguồn |
| `meetingHostId` | UUID hoặc null | Chủ trì cuộc họp nguồn, task-service lưu lúc tạo việc |
| `createdBy` | UUID hoặc null | null với việc AI trích xuất |

### tasks.suggested

| Mục | Nội dung |
|---|---|
| Producer | task-service, sau khi xử lý xong `actionitems.extracted` (UC-TASK-01 bước 6) |
| Consumer | notification-service: `TASKS_SUGGESTED` "Có N việc gợi ý chờ duyệt" cho chủ trì. Không gửi khi `suggestedCount = 0` |
| Key | `meetingId` |
| Điều kiện phát | Mỗi `actionitems.extracted` một message |

| Trường | Kiểu | Bắt buộc | Mô tả |
|---|---|---|---|
| `meetingId` | UUID | Có | |
| `teamId` | UUID | Có | |
| `hostId` | UUID | Có | |
| `meetingTitle` | string | Có | |
| `generation` | integer | Có | |
| `suggestedCount` | integer | Có | |
| `replacedCount` | integer | Có | Số việc `SUGGESTED` cũ bị thay khi trích xuất lại |

```json
{
  "messageId": "00000000-0000-4000-8000-000000000501",
  "eventType": "tasks.suggested",
  "occurredAt": "2026-12-15T04:04:02Z",
  "meetingId": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
  "teamId": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
  "hostId": "11111111-1111-4111-8111-111111111111",
  "meetingTitle": "Họp sprint 3",
  "generation": 1,
  "suggestedCount": 4,
  "replacedCount": 0
}
```

### tasks.unassigned

| Mục | Nội dung |
|---|---|
| Producer | task-service, khi xử lý `team.member-removed` |
| Consumer | notification-service: `TEAM_MEMBER_REMOVED` cho trưởng nhóm, kèm danh sách việc vừa mất người phụ trách (UC-TEAM-04 bước 6). Không gửi khi danh sách rỗng |
| Key | `teamId` |
| Điều kiện phát | Mỗi `team.member-removed` một message, kể cả khi không có việc nào |

| Trường | Kiểu | Bắt buộc | Mô tả |
|---|---|---|---|
| `teamId` | UUID | Có | |
| `userId` | UUID | Có | Người rời nhóm |
| `ownerId` | UUID | Có | Lấy từ `team.member-removed` |
| `sourceMessageId` | UUID | Có | `messageId` của `team.member-removed` |
| `tasks` | object[] | Có | `taskId`, `title`, `dueAt` |

```json
{
  "messageId": "00000000-0000-4000-8000-000000000502",
  "eventType": "tasks.unassigned",
  "occurredAt": "2026-12-14T08:00:03Z",
  "teamId": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
  "userId": "33333333-3333-4333-8333-333333333333",
  "ownerId": "11111111-1111-4111-8111-111111111111",
  "sourceMessageId": "00000000-0000-4000-8000-000000000203",
  "tasks": [
    { "taskId": "cccccccc-cccc-4ccc-8ccc-cccccccccccc", "title": "Viết đặc tả Kafka", "dueAt": "2026-12-17T10:00:00Z" }
  ]
}
```

### task.assigned

| Mục | Nội dung |
|---|---|
| Producer | task-service: UC-TASK-02 (chấp nhận việc có người phụ trách), UC-TASK-03, UC-TASK-04, xử lý `team.member-removed` |
| Consumer | notification-service: `TASK_ASSIGNED` "Bạn được giao việc" và email cho `assigneeId`; "Việc đã được chuyển cho người khác" cho `previousAssigneeId`. Bỏ qua khi `reason = MEMBER_REMOVED`, vì `tasks.unassigned` đã báo trưởng nhóm |
| Key | `taskId` |
| Điều kiện phát | Người phụ trách đổi, kể cả gán lần đầu và bỏ trống (BR-TASK-07) |

| Trường | Kiểu | Bắt buộc | Mô tả |
|---|---|---|---|
| Trường dùng chung | | Có | Bảng đầu mục task-service |
| `assigneeId` | UUID | Không | null khi bỏ người phụ trách |
| `previousAssigneeId` | UUID | Không | null khi gán lần đầu |
| `assignedBy` | UUID | Không | null khi hệ thống bỏ người vì rời nhóm |
| `reason` | enum | Có | `REVIEW_ACCEPTED`, `CREATED`, `REASSIGNED`, `MEMBER_REMOVED` |

```json
{
  "messageId": "00000000-0000-4000-8000-000000000503",
  "eventType": "task.assigned",
  "occurredAt": "2026-12-15T05:00:00Z",
  "taskId": "cccccccc-cccc-4ccc-8ccc-cccccccccccc",
  "taskVersion": 2,
  "teamId": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
  "title": "Hoàn thiện màn hình biên bản",
  "dueAt": "2026-12-17T10:00:00Z",
  "meetingId": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
  "meetingHostId": "11111111-1111-4111-8111-111111111111",
  "createdBy": null,
  "assigneeId": "22222222-2222-4222-8222-222222222222",
  "previousAssigneeId": null,
  "assignedBy": "11111111-1111-4111-8111-111111111111",
  "reason": "REVIEW_ACCEPTED"
}
```

### task.status-changed

| Mục | Nội dung |
|---|---|
| Producer | task-service: UC-TASK-02 (`SUGGESTED` sang `OPEN` hoặc `REJECTED`), UC-TASK-05 |
| Consumer | notification-service: `TASK_DONE` cho `meetingHostId`, hoặc `createdBy` nếu không có cuộc họp nguồn, khi `toStatus = DONE`. Khi `toStatus = CANCELLED` báo người phụ trách bằng loại `TASK_ASSIGNED`, chỉ trong app (UC-TASK-05 A2). Không báo người trùng `changedBy`. Các chuyển khác không tạo thông báo |
| Key | `taskId` |
| Điều kiện phát | Mỗi lần trạng thái đổi (BR-TASK-07) |

| Trường | Kiểu | Bắt buộc | Mô tả |
|---|---|---|---|
| Trường dùng chung | | Có | |
| `assigneeId` | UUID | Không | |
| `fromStatus`, `toStatus` | enum | Có | `SUGGESTED`, `OPEN`, `IN_PROGRESS`, `DONE`, `REJECTED`, `CANCELLED` |
| `changedBy` | UUID | Có | |
| `reason` | string | Không | Lý do mở lại hoặc hủy, tối đa 500 ký tự |

```json
{
  "messageId": "00000000-0000-4000-8000-000000000504",
  "eventType": "task.status-changed",
  "occurredAt": "2026-12-17T09:00:00Z",
  "taskId": "cccccccc-cccc-4ccc-8ccc-cccccccccccc",
  "taskVersion": 4,
  "teamId": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
  "title": "Hoàn thiện màn hình biên bản",
  "dueAt": "2026-12-17T10:00:00Z",
  "meetingId": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
  "meetingHostId": "11111111-1111-4111-8111-111111111111",
  "createdBy": null,
  "assigneeId": "22222222-2222-4222-8222-222222222222",
  "fromStatus": "IN_PROGRESS",
  "toStatus": "DONE",
  "changedBy": "22222222-2222-4222-8222-222222222222",
  "reason": null
}
```

### task.due-soon, task.overdue

| Mục | Nội dung |
|---|---|
| Producer | Scheduler của task-service, mỗi 15 phút (UC-TASK-07) |
| Consumer | notification-service: `TASK_DUE_SOON` hoặc `TASK_OVERDUE` trong app và email cho người phụ trách. `TASK_OVERDUE` báo thêm `meetingHostId`, hoặc `createdBy` |
| Key | `taskId` |
| Điều kiện phát | Việc `OPEN` hoặc `IN_PROGRESS`, có hạn và người phụ trách. `task.due-soon` khi còn tối đa 24 giờ; `task.overdue` khi vừa quá hạn. Mỗi giá trị `dueAt` phát tối đa một lần mỗi loại (V13) |
| Ghi chú | Đặt cờ đã nhắc không tăng `version` của việc, nên `taskVersion` là version hiện tại. Người đang sửa việc không bị `CONCURRENT_UPDATE` vì lần nhắc |

| Trường | Kiểu | Bắt buộc | Mô tả |
|---|---|---|---|
| Trường dùng chung | | Có | `dueAt` luôn có giá trị |
| `assigneeId` | UUID | Có | |
| `timezone` | string | Có | Múi giờ nhóm để hiện hạn trong email |

```json
{
  "messageId": "00000000-0000-4000-8000-000000000505",
  "eventType": "task.due-soon",
  "occurredAt": "2026-12-16T10:00:00Z",
  "taskId": "cccccccc-cccc-4ccc-8ccc-cccccccccccc",
  "taskVersion": 3,
  "teamId": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
  "title": "Hoàn thiện màn hình biên bản",
  "dueAt": "2026-12-17T10:00:00Z",
  "meetingId": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
  "meetingHostId": "11111111-1111-4111-8111-111111111111",
  "createdBy": null,
  "assigneeId": "22222222-2222-4222-8222-222222222222",
  "timezone": "Asia/Ho_Chi_Minh"
}
```

```json
{
  "messageId": "00000000-0000-4000-8000-000000000506",
  "eventType": "task.overdue",
  "occurredAt": "2026-12-17T10:15:00Z",
  "taskId": "cccccccc-cccc-4ccc-8ccc-cccccccccccc",
  "taskVersion": 3,
  "teamId": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
  "title": "Hoàn thiện màn hình biên bản",
  "dueAt": "2026-12-17T10:00:00Z",
  "meetingId": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
  "meetingHostId": "11111111-1111-4111-8111-111111111111",
  "createdBy": null,
  "assigneeId": "22222222-2222-4222-8222-222222222222",
  "timezone": "Asia/Ho_Chi_Minh"
}
```

---

## focus-service

### focus.live-status

| Mục | Nội dung |
|---|---|
| Producer | focus-service, UC-FOCUS-04 bước 3 và A1; tự tạm dừng, tiếp tục, đóng phiên giám sát |
| Consumer | notification-service: đẩy lên `/topic/meetings/{id}/focus`, chỉ chủ trì nghe được. Bỏ message có `sequence` nhỏ hơn bản đã đẩy |
| Key | `meetingId` |
| Điều kiện phát | Một trong hai con số đổi khi cuộc họp `LIVE` hoặc `PAUSED`. Không phát sau khi cuộc họp kết thúc |

| Trường | Kiểu | Bắt buộc | Mô tả |
|---|---|---|---|
| `meetingId` | UUID | Có | |
| `hostId` | UUID | Có | |
| `distractedCount` | integer | Có | Số người có ít nhất một cảnh báo mở |
| `monitoredCount` | integer | Có | Số người có phiên `ACTIVE` |
| `sequence` | integer | Có | Tăng theo từng cuộc họp |

Payload không có `userId` của người bị cảnh báo (BR-FOCUS-03).

```json
{
  "messageId": "00000000-0000-4000-8000-000000000601",
  "eventType": "focus.live-status",
  "occurredAt": "2026-12-15T03:35:00Z",
  "meetingId": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
  "hostId": "11111111-1111-4111-8111-111111111111",
  "distractedCount": 1,
  "monitoredCount": 3,
  "sequence": 7
}
```

### focus.report-ready

| Mục | Nội dung |
|---|---|
| Producer | focus-service, UC-FOCUS-05 bước 3 |
| Consumer | notification-service: `FOCUS_REPORT_READY` cho chủ trì; "Bạn có N cảnh báo, giải trình trước ngày ..." cho từng người trong `participantsWithWarnings`. Chủ trì có trong danh sách thì nhận một thông báo gộp cả số cảnh báo của mình |
| Key | `meetingId` |
| Điều kiện phát | Báo cáo được tạo sau `meeting.ended` của cuộc họp có bật giám sát. Phát một lần: cảnh báo gửi muộn tới 5 phút sau đó làm tính lại báo cáo nhưng không phát lại, nên `warningCount` có thể thấp hơn báo cáo |

| Trường | Kiểu | Bắt buộc | Mô tả |
|---|---|---|---|
| `meetingId` | UUID | Có | |
| `teamId` | UUID | Có | |
| `hostId` | UUID | Có | |
| `meetingTitle` | string | Có | |
| `disputeDeadline` | date-time | Có | |
| `reviewDeadline` | date-time | Có | |
| `participantsWithWarnings` | object[] | Có | `userId`, `warningCount`. Người không có cảnh báo không nằm ở đây |

```json
{
  "messageId": "00000000-0000-4000-8000-000000000602",
  "eventType": "focus.report-ready",
  "occurredAt": "2026-12-15T04:00:20Z",
  "meetingId": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
  "teamId": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
  "hostId": "11111111-1111-4111-8111-111111111111",
  "meetingTitle": "Họp sprint 3",
  "disputeDeadline": "2026-12-22T04:00:20Z",
  "reviewDeadline": "2026-12-29T04:00:20Z",
  "participantsWithWarnings": [
    { "userId": "33333333-3333-4333-8333-333333333333", "warningCount": 2 }
  ]
}
```

### focus.warning-disputed

| Mục | Nội dung |
|---|---|
| Producer | focus-service, UC-FOCUS-07 bước 2 |
| Consumer | notification-service: `FOCUS_DISPUTE_SUBMITTED` "Có giải trình mới cần xử lý" cho chủ trì (UC-FOCUS-07 bước 3) |
| Key | `warningId` |
| Điều kiện phát | Cảnh báo chuyển `DISPUTED` |

| Trường | Kiểu | Bắt buộc | Mô tả |
|---|---|---|---|
| `warningId` | UUID | Có | |
| `meetingId` | UUID | Có | |
| `hostId` | UUID | Có | |
| `userId` | UUID | Có | Người giải trình |
| `displayName` | string | Có | |
| `meetingTitle` | string | Có | |
| `reviewDeadline` | date-time | Có | |

Lý do giải trình không đi qua Kafka. Chủ trì đọc nó ở SCR-16 qua REST.

```json
{
  "messageId": "00000000-0000-4000-8000-000000000603",
  "eventType": "focus.warning-disputed",
  "occurredAt": "2026-12-16T01:00:00Z",
  "warningId": "dddddddd-dddd-4ddd-8ddd-dddddddddddd",
  "meetingId": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
  "hostId": "11111111-1111-4111-8111-111111111111",
  "userId": "33333333-3333-4333-8333-333333333333",
  "displayName": "Hà",
  "meetingTitle": "Họp sprint 3",
  "reviewDeadline": "2026-12-29T04:00:20Z"
}
```

### focus.dispute-resolved

| Mục | Nội dung |
|---|---|
| Producer | focus-service, UC-FOCUS-08 bước 3 |
| Consumer | notification-service: `FOCUS_DISPUTE_RESOLVED` cho người giải trình |
| Key | `warningId` |
| Điều kiện phát | Cảnh báo chuyển `UPHELD` hoặc `DISMISSED` do chủ trì quyết định. Hết hạn xử lý (UC-FOCUS-08 A1) không phát |

| Trường | Kiểu | Bắt buộc | Mô tả |
|---|---|---|---|
| `warningId` | UUID | Có | |
| `meetingId` | UUID | Có | |
| `userId` | UUID | Có | Người giải trình, người nhận thông báo |
| `meetingTitle` | string | Có | |
| `decision` | enum | Có | `UPHELD`, `DISMISSED` |
| `resolvedBy` | UUID | Có | |

Phản hồi của chủ trì không đi qua Kafka. Người giải trình đọc nó ở SCR-17.

```json
{
  "messageId": "00000000-0000-4000-8000-000000000604",
  "eventType": "focus.dispute-resolved",
  "occurredAt": "2026-12-17T02:00:00Z",
  "warningId": "dddddddd-dddd-4ddd-8ddd-dddddddddddd",
  "meetingId": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
  "userId": "33333333-3333-4333-8333-333333333333",
  "meetingTitle": "Họp sprint 3",
  "decision": "DISMISSED",
  "resolvedBy": "11111111-1111-4111-8111-111111111111"
}
```
