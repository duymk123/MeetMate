# Use case nhóm Cuộc họp

Service chính: meeting-service. Máy trạng thái cuộc họp ở mục 9.1 SYSTEM-OVERVIEW: `SCHEDULED`, `LIVE`, `PAUSED`, `ENDED`, `CANCELLED`. Vai trò trong cuộc họp là `HOST` (chủ trì) và `PARTICIPANT` (người tham gia).

Trạng thái của một người trong cuộc họp (`meeting_participants.status`):

| Trạng thái | Nghĩa |
|---|---|
| `INVITED` | Được mời, chưa vào phòng |
| `JOINED` | Đang ở trong phòng họp trên desktop |
| `LEFT` | Đã vào rồi rời; vào lại được khi cuộc họp chưa kết thúc |
| `REMOVED` | Bị bỏ khỏi cuộc họp do rời nhóm hoặc bị xóa khỏi nhóm |

Quy tắc dùng chung của nhóm:

| Mã | Quy tắc |
|---|---|
| BR-MEET-01 | Mọi thành viên nhóm tạo được cuộc họp; người tạo là chủ trì (C11). Mỗi cuộc họp có đúng một chủ trì. |
| BR-MEET-02 | Chỉ thành viên hiện tại của nhóm được mời vào cuộc họp của nhóm. |
| BR-MEET-03 | Khi tạo cuộc họp, meeting-service chụp các giá trị của nhóm vào cuộc họp: chế độ LLM, thời gian lưu phiên âm và biên bản, chính sách giám sát (C04, C05, C13). |
| BR-MEET-04 | Chính sách của cuộc họp (nơi họp, chế độ thu âm, giám sát, camera, mức ngưỡng) chỉ sửa được khi cuộc họp còn `SCHEDULED`. Lúc bắt đầu, chính sách bị khóa. |
| BR-MEET-05 | Điều khoản đồng ý sinh từ chính sách của cuộc họp và có `termsVersion`. Sửa chính sách thì `termsVersion` đổi và mọi đồng ý cũ mất hiệu lực. |
| BR-MEET-06 | Người chưa đồng ý điều khoản phiên bản hiện tại không vào được phòng họp và không gửi được audio. Chủ trì cũng phải đồng ý. |
| BR-MEET-07 | Chủ trì bắt đầu được từ thời điểm theo V06. |
| BR-MEET-08 | Cuộc họp `LIVE` hoặc `PAUSED` quá V07 thì hệ thống tự kết thúc. |
| BR-MEET-09 | Cuộc họp trong MeetMate (`callMode = IN_APP`) luôn thu âm `PER_DEVICE` và không có đường link họp ngoài (C18). |

---

## UC-MEET-01. Lên lịch cuộc họp

| Mục | Nội dung |
|---|---|
| Actor chính | Thành viên nhóm (trở thành chủ trì) |
| Service | meeting-service, team-service (kiểm thành viên), notification-service |
| Ưu tiên | M |
| Kích hoạt | Người dùng bấm "Tạo cuộc họp" ở SCR-08 hoặc SCR-06 |
| Tiền điều kiện | Người tạo là thành viên của nhóm được chọn |
| Hậu điều kiện | Cuộc họp `SCHEDULED`; chủ trì và người được mời có trong `meeting_participants` trạng thái `INVITED`; phát `meeting.scheduled` |

Dữ liệu vào:

| Trường | Ràng buộc |
|---|---|
| Nhóm | Bắt buộc, nhóm người tạo đang là thành viên |
| Tiêu đề | Bắt buộc, 3 đến 200 ký tự |
| Mô tả | Tùy chọn, tối đa 2000 ký tự |
| Thời gian bắt đầu | Bắt buộc, không sớm hơn hiện tại 5 phút |
| Thời lượng dự kiến | 15 phút đến 4 giờ, mặc định 60 phút |
| Chương trình họp | Tùy chọn, tối đa 20 mục, mỗi mục 1 đến 200 ký tự |
| Người được mời | Chọn từ thành viên nhóm, mặc định tất cả |
| Họp ở đâu | `IN_APP`: gọi video trong MeetMate (form chọn sẵn); `EXTERNAL`: link ngoài hoặc họp trực tiếp (C18). Request không có trường này là `EXTERNAL` |
| Chế độ thu âm | `PER_DEVICE` (mặc định), `HOST_LOOPBACK`, `ROOM` (C02). Họp `IN_APP` chỉ dùng `PER_DEVICE`, form không hỏi |
| Giám sát tập trung | Bật hay tắt, mức ngưỡng, bật camera hay không; mặc định lấy từ chính sách nhóm (UC-FOCUS-01) |
| Đường link họp ngoài | Tùy chọn, chỉ có với `EXTERNAL`: link Meet, Zoom hoặc Teams để thành viên bấm mở; MeetMate không đọc nội dung link |

Luồng chính:

1. Desktop mở SCR-09, điền sẵn giá trị mặc định của nhóm.
2. Người dùng nhập thông tin và bấm "Lên lịch".
3. meeting-service gọi team-service kiểm người tạo là thành viên và lấy danh sách thành viên, cài đặt nhóm.
4. meeting-service kiểm mọi người được mời là thành viên, chụp cài đặt nhóm (BR-MEET-03), tạo `meetings` trạng thái `SCHEDULED`, `meeting_participants`, `agenda_items`, sinh `termsVersion`, ghi outbox `meeting.scheduled`.
5. notification-service gửi thông báo và email mời họp cho người được mời.
6. Desktop mở chi tiết cuộc họp ở SCR-08.

Luồng thay thế:

- A1. Họp ngay: người dùng bấm "Họp ngay" thay vì "Lên lịch". Thời gian bắt đầu là hiện tại. Sau bước 4, desktop mở SCR-10 cho chủ trì.
- A2. Chọn `HOST_LOOPBACK` (bước 2): desktop nhắc chủ trì cần bật âm thanh cuộc họp trên loa hoặc tai nghe của máy mình, MeetMate sẽ thu cả âm thanh hệ thống.
- A3. Chọn `ROOM` (bước 2): desktop nhắc chỉ một máy trong phòng được gửi audio. Người được mời vẫn vào phòng trên máy mình để xem phiên âm, nhưng máy họ không gửi audio.

Ngoại lệ:

- E1. Người tạo không phải thành viên: `NOT_FOUND` (404) cho nhóm.
- E2. Có người được mời không còn là thành viên: `INVITEE_NOT_TEAM_MEMBER` (400) kèm danh sách.
- E3. Chính sách nhóm không cho bật camera mà người dùng bật: `CAMERA_NOT_ALLOWED_BY_TEAM` (400).
- E4. team-service không phản hồi: `TEAM_SERVICE_UNAVAILABLE` (503). Không tạo cuộc họp.
- E5. Gửi lặp do mạng: request có `Idempotency-Key`; gửi lại cùng key trả lại cuộc họp đã tạo (200).
- E6. Họp `IN_APP` kèm chế độ thu âm khác `PER_DEVICE` hoặc kèm link họp ngoài: `VALIDATION_ERROR` (400).

Quy tắc nghiệp vụ: BR-MEET-01 đến 03, BR-MEET-05, BR-MEET-09.

Màn hình: SCR-09, SCR-08.

---

## UC-MEET-02. Sửa, hủy cuộc họp

| Mục | Nội dung |
|---|---|
| Actor chính | Chủ trì |
| Service | meeting-service, notification-service |
| Ưu tiên | M |
| Kích hoạt | Chủ trì bấm "Sửa" hoặc "Hủy cuộc họp" ở chi tiết cuộc họp |
| Tiền điều kiện | Cuộc họp `SCHEDULED`; người thao tác là chủ trì |
| Hậu điều kiện | Sửa: cuộc họp cập nhật, phát `meeting.updated`. Hủy: cuộc họp `CANCELLED`, phát `meeting.cancelled` |

Luồng chính (sửa):

1. Chủ trì mở SCR-09 ở chế độ sửa, sửa các trường như UC-MEET-01.
2. Chủ trì bấm "Lưu".
3. meeting-service kiểm `version`, cập nhật. Nếu chính sách thay đổi, sinh `termsVersion` mới và xóa hiệu lực các đồng ý cũ (BR-MEET-05).
4. meeting-service ghi outbox `meeting.updated`, payload nêu trường nào đổi và người được thêm, người bị bỏ.
5. notification-service báo người được mời: đổi giờ, thêm người, bỏ người, điều khoản thay đổi cần đồng ý lại.

Luồng thay thế:

- A1. Hủy cuộc họp: chủ trì bấm "Hủy cuộc họp", nhập lý do (tùy chọn, tối đa 500 ký tự), xác nhận. meeting-service chuyển `CANCELLED`, ghi outbox `meeting.cancelled`. notification-service báo mọi người được mời.
- A2. Có người đang gọi trong phòng chờ (phòng mở trước giờ họp theo V06): đổi sang `EXTERNAL` hoặc hủy thì meeting-service báo LiveKit đóng phòng gọi; bỏ một người khỏi danh sách mời thì ngắt người đó.

Ngoại lệ:

- E1. Không phải chủ trì: `FORBIDDEN` (403).
- E2. Cuộc họp đã `LIVE`, `PAUSED`, `ENDED` hoặc `CANCELLED`: `INVALID_STATE` (409).
- E3. Sửa đồng thời: `CONCURRENT_UPDATE` (409).
- E4. Kiểu họp, chế độ thu âm và link sau khi sửa không khớp BR-MEET-09: `VALIDATION_ERROR` (400).

Quy tắc nghiệp vụ: BR-MEET-02, BR-MEET-04, BR-MEET-05, BR-MEET-09.

Màn hình: SCR-09, SCR-08.

---

## UC-MEET-03. Xem lịch và danh sách cuộc họp

| Mục | Nội dung |
|---|---|
| Actor chính | Thành viên |
| Service | meeting-service |
| Ưu tiên | M |
| Kích hoạt | Người dùng mở SCR-08 |
| Tiền điều kiện | Đang đăng nhập |
| Hậu điều kiện | Không thay đổi dữ liệu |

Luồng chính:

1. Desktop gọi danh sách cuộc họp mà người dùng được mời, mặc định tab "Tất cả" (mọi trạng thái) sắp theo giờ hẹn, mới nhất lên đầu.
2. Mỗi dòng hiện tiêu đề, nhóm, giờ bắt đầu theo múi giờ nhóm, chủ trì, trạng thái, nhãn "Cần đồng ý điều khoản" nếu người dùng chưa đồng ý phiên bản hiện tại.
3. Người dùng chọn một cuộc họp để xem chi tiết: mô tả, chương trình, người được mời, chế độ thu âm, giám sát, link họp ngoài.

Luồng thay thế:

- A1. Tab "Đang diễn ra" (`LIVE`, `PAUSED`): có nút "Vào phòng".
- A2. Tab "Đã kết thúc" (`ENDED`): hiện trạng thái xử lý AI và trạng thái biên bản, nút mở biên bản, phiên âm.
- A3. Dạng lịch: xem theo tuần hoặc tháng.
- A4. Lọc theo nhóm, tìm theo tiêu đề. Phân trang `size` tối đa 50.
- A5. Cuộc họp vừa đổi trạng thái: desktop nhận `/topic/meetings/{id}/state` và cập nhật dòng tương ứng mà không cần tải lại.
- A6. Tab "Sắp tới" (`SCHEDULED`): sắp theo giờ hẹn tăng dần.

Ngoại lệ: không có ngoại lệ riêng.

Quy tắc nghiệp vụ: người dùng chỉ thấy cuộc họp mình có trong `meeting_participants` (trừ `REMOVED`). Biên bản đã phát hành xem được bởi mọi thành viên nhóm theo V10, nên tab "Tất cả" và "Đã kết thúc" của SCR-06 hiện cả cuộc họp người dùng không được mời, chỉ kèm nút xem biên bản.

Màn hình: SCR-08, SCR-06.

---

## UC-MEET-04. Đọc và đồng ý điều khoản ghi âm, giám sát

| Mục | Nội dung |
|---|---|
| Actor chính | Người tham gia (gồm cả chủ trì) |
| Service | meeting-service |
| Ưu tiên | M |
| Kích hoạt | Người dùng mở SCR-10 của cuộc họp chưa đồng ý phiên bản điều khoản hiện tại |
| Tiền điều kiện | Người dùng có trong danh sách mời; cuộc họp `SCHEDULED`, `LIVE` hoặc `PAUSED` |
| Hậu điều kiện | Có `meeting_consents` với `termsVersion` hiện tại, thời điểm đồng ý |

Khi còn `SCHEDULED`, meeting-service đọc `GET /internal/audio-retention` trước khi trả điều khoản, ghi đồng ý, cho vào phòng chờ và bắt đầu họp. Nếu số ngày thay đổi, tăng `termsVersion` và yêu cầu đồng ý lại, kể cả chủ trì. Không xác minh được thì trả `AI_SERVICE_UNAVAILABLE` (503). Khi vào `LIVE`, hạn đã chốt không đổi trong suốt cuộc họp, kể cả lúc tạm dừng. Sự kiện `meeting.ended` mang số ngày đã chốt.

Nội dung điều khoản sinh theo chính sách cuộc họp, gồm:

1. Cuộc họp được ghi âm theo chế độ nào và audio được giữ bao lâu (C13).
2. Lời nói được phiên âm trên máy chủ của MeetMate (C03).
3. Nếu chế độ LLM là `EXTERNAL_API`: nội dung phiên âm được gửi tới nhà cung cấp LLM bên ngoài để tóm tắt và trích xuất công việc (C04).
4. Nếu họp trong MeetMate: tiếng, hình camera và màn hình chia sẻ đi qua máy chủ của LiveKit; LiveKit chỉ nhận mã người dùng và mã cuộc họp; không ghi hình; camera tắt khi vào phòng; tạm dừng ghi thì cuộc gọi vẫn tiếp tục (C18).
5. Nếu bật giám sát: các tín hiệu được theo dõi, camera có được dùng không, ảnh dùng để giám sát và tên cửa sổ không rời máy, người trong phòng thấy camera đang bật hay tắt (họp trong MeetMate thì thấy hình khi người đó bật camera của cuộc gọi, và tắt camera cuộc gọi thì giám sát vẫn chạy), chủ trì chỉ thấy số người mất tập trung trong lúc họp, báo cáo theo từng người có sau họp, quyền giải trình, thời hạn xóa dữ liệu giám sát (C05, C06, C13).

Luồng chính:

1. Desktop hiện điều khoản.
2. Người dùng bấm "Tôi đồng ý".
3. meeting-service kiểm `termsVersion` gửi lên trùng phiên bản hiện tại, lưu `meeting_consents`.
4. Desktop mở bước kiểm tra thiết bị của UC-MEET-05.

Luồng thay thế:

- A1. Từ chối: người dùng bấm "Không đồng ý". Desktop báo người dùng không vào được phòng họp trên MeetMate, vẫn họp được trên ứng dụng họp ngoài (chỉ với `EXTERNAL`) và vẫn xem biên bản sau khi phát hành. meeting-service không lưu gì.

Ngoại lệ:

- E1. `termsVersion` cũ do chủ trì vừa sửa chính sách: `TERMS_OUTDATED` (409). Desktop tải điều khoản mới và hiện lại.
- E2. Cuộc họp đã `ENDED` hoặc `CANCELLED`: `INVALID_STATE` (409).

Quy tắc nghiệp vụ: BR-MEET-05, BR-MEET-06.

Màn hình: SCR-10.

---

## UC-MEET-05. Tham gia cuộc họp

| Mục | Nội dung |
|---|---|
| Actor chính | Người tham gia |
| Service | meeting-service, notification-service; ai-service và focus-service khi cuộc họp `LIVE` |
| Ưu tiên | M |
| Kích hoạt | Người dùng bấm "Vào phòng" |
| Tiền điều kiện | Có trong danh sách mời; đã đồng ý điều khoản hiện tại; cuộc họp `LIVE`, `PAUSED`, hoặc `SCHEDULED` và đã tới thời điểm theo V06 |
| Hậu điều kiện | `meeting_participants.status = JOINED`; phát `participant.joined`; nếu cuộc họp `LIVE` thì desktop bắt đầu gửi audio và mở phiên giám sát; nếu họp trong MeetMate thì desktop vào cuộc gọi |

Luồng chính:

1. Desktop hiện bước kiểm tra thiết bị ở SCR-10: chọn mic, thanh mức âm thanh, khuyến nghị dùng tai nghe với chế độ `PER_DEVICE`. Nếu cuộc họp bật camera, desktop xin quyền camera và hiện khung xem trước chỉ trên máy.
2. Người dùng bấm "Vào phòng".
3. meeting-service kiểm điều kiện, chuyển trạng thái người đó sang `JOINED`, ghi outbox `participant.joined`.
4. Desktop mở SCR-11, đăng ký nghe `/topic/meetings/{id}/transcript` và `/topic/meetings/{id}/state`.
5. Nếu cuộc họp `LIVE`: desktop mở `/ws/audio` (UC-TRANS-01) và bắt đầu phiên giám sát nếu cuộc họp bật giám sát (UC-FOCUS-02).
6. Nếu cuộc họp `IN_APP`: desktop vào cuộc gọi theo A7, không chờ cuộc họp `LIVE`.

Luồng thay thế:

- A1. Cuộc họp còn `SCHEDULED` (bước 5): desktop hiện "Đang chờ chủ trì bắt đầu". Khi nhận sự kiện bắt đầu ở `/topic/meetings/{id}/state`, desktop làm bước 5.
- A2. Máy không gửi audio: với chế độ `HOST_LOOPBACK` và `ROOM`, chỉ máy chủ trì (hoặc máy được chọn ở phòng họp) gửi audio. Máy khác chỉ xem phiên âm, vẫn chạy giám sát nếu bật.
- A3. Rời phòng: người dùng bấm "Rời phòng". Desktop đóng `/ws/audio`, kết thúc phiên giám sát. meeting-service chuyển sang `LEFT`, ghi outbox `participant.left`. Người dùng vào lại được bằng luồng chính, không phải đồng ý lại nếu điều khoản không đổi.
- A4. Mất kết nối: desktop tự nối lại. Quá 2 phút không nối lại được, meeting-service coi như rời phòng (`LEFT`).
- A5. Tắt mic MeetMate: SCR-11 luôn hiện nút "Tắt mic MeetMate". Bấm thì desktop ngừng gửi audio. Nút này độc lập với nút tắt mic của ứng dụng họp ngoài; desktop nhắc điều này khi người dùng vào phòng lần đầu. Họp trong MeetMate thì chỉ có một nút "Tắt mic" cho cả cuộc gọi và phiên âm.
- A6. Trạng thái mic, camera: khi mic hoặc camera của MeetMate trên máy đổi giữa bật và tắt, desktop gửi heartbeat ngay kèm `micOn`, `cameraOn`. meeting-service lưu và ghi outbox `participant.media-changed` khi giá trị thật sự đổi; notification-service đẩy `/topic/meetings/{id}/state` kind `PARTICIPANT_MEDIA_CHANGED`, desktop của mọi người tải lại danh sách "Trong phòng". Mic chỉ hiện với máy được gửi audio (A2), camera chỉ hiện khi cuộc họp bật camera. Đây là mic, camera của MeetMate, không phải của ứng dụng họp ngoài. Họp trong MeetMate thì `cameraOn` là camera của cuộc gọi và luôn hiện; camera giám sát không tính. Vào phòng thì cả hai về tắt; người không `JOINED` luôn là tắt.
- A7. Gọi video trong MeetMate (`IN_APP`, C18):
  1. Desktop xin vé `POST /meetings/{id}/call-token`. meeting-service kiểm người gọi `JOINED`, đã đồng ý điều khoản hiện tại, cuộc họp chưa kết thúc, rồi trả vé hạn 10 phút.
  2. Desktop nối thẳng tới LiveKit. Mic bật, camera tắt. Tên người trong ô hình lấy từ danh sách người họp.
  3. SCR-11 hiện lưới hình, nút mic, camera, chia sẻ màn hình. Chỉ chia sẻ được cả màn hình; máy có nhiều màn hình thì chọn một. Không gửi âm thanh hệ thống.
  4. Mở màn hình khác trong app thì cuộc gọi, phiên âm và chia sẻ màn hình vẫn chạy; thanh đầu trang luôn cho biết đang trong phòng và có nút dừng chia sẻ.
  5. Rời phòng, cuộc họp kết thúc hoặc đăng xuất thì desktop ngắt cuộc gọi, tắt mic, camera, dừng chia sẻ.
  6. Mất mạng thì desktop tự nối lại, quá lâu thì xin vé mới. Bị đưa ra khỏi phòng gọi, phòng gọi bị đóng, hoặc cùng tài khoản vào gọi ở máy khác thì không tự nối lại.

Ngoại lệ:

- E1. Chưa đồng ý điều khoản hiện tại: `CONSENT_REQUIRED` (409). Desktop quay về UC-MEET-04.
- E2. Không có trong danh sách mời hoặc đã `REMOVED`: `NOT_FOUND` (404).
- E3. Chưa tới thời điểm vào phòng: `MEETING_NOT_OPEN_YET` (409) kèm thời điểm mở.
- E4. Cuộc họp đã kết thúc hoặc bị hủy: `INVALID_STATE` (409).
- E5. Không có quyền mic của hệ điều hành: desktop hướng dẫn mở cài đặt quyền mic của Windows. Người dùng vẫn vào phòng được nhưng không gửi audio.
- E6. Không gọi video được (A7): cuộc họp `EXTERNAL`, đã kết thúc hoặc người gọi không `JOINED` trả `INVALID_STATE` (409); chưa đồng ý điều khoản hiện tại trả `CONSENT_REQUIRED` (409); server chưa có khóa LiveKit trả `CALL_SERVICE_UNAVAILABLE` (503). LiveKit không nối được hoặc hết hạn mức thì desktop báo và cho thử lại. Mọi trường hợp, phòng họp, phiên âm và giám sát vẫn chạy.

Quy tắc nghiệp vụ: BR-MEET-06, BR-MEET-07, BR-MEET-09.

Màn hình: SCR-10, SCR-11.

---

## UC-MEET-06. Bắt đầu cuộc họp

| Mục | Nội dung |
|---|---|
| Actor chính | Chủ trì |
| Service | meeting-service; ai-service, focus-service, notification-service nhận sự kiện |
| Ưu tiên | M |
| Kích hoạt | Chủ trì bấm "Bắt đầu" ở SCR-11 |
| Tiền điều kiện | Cuộc họp `SCHEDULED`; đã tới thời điểm theo V06; chủ trì đã đồng ý điều khoản và đang `JOINED` |
| Hậu điều kiện | Cuộc họp `LIVE`, có `started_at`; chính sách bị khóa; phát `meeting.started` |

Luồng chính:

1. Chủ trì bấm "Bắt đầu".
2. meeting-service chuyển `SCHEDULED` sang `LIVE` bằng cập nhật có điều kiện trạng thái, lưu `started_at`, ghi outbox `meeting.started`. Payload gồm chế độ thu âm, chính sách giám sát đã khóa, danh sách người tham gia.
3. ai-service tạo bản ghi luồng cho cuộc họp, sẵn sàng nhận audio.
4. focus-service lưu `meeting_focus_policies` từ payload.
5. notification-service đẩy trạng thái mới lên `/topic/meetings/{id}/state` và gửi thông báo "Cuộc họp đã bắt đầu" cho người được mời chưa vào phòng.
6. Các desktop đang `JOINED` bắt đầu gửi audio và mở phiên giám sát (UC-MEET-05 bước 5).

Luồng thay thế: không có.

Ngoại lệ:

- E1. Không phải chủ trì: `FORBIDDEN` (403).
- E2. Cuộc họp không còn `SCHEDULED` (bấm lặp hoặc đã hủy): `INVALID_STATE` (409). Nếu đã `LIVE`, desktop coi như thành công.
- E3. Chưa tới thời điểm: `MEETING_NOT_OPEN_YET` (409).

Quy tắc nghiệp vụ: BR-MEET-04, BR-MEET-07.

Màn hình: SCR-11.

---

## UC-MEET-07. Tạm dừng, tiếp tục ghi âm

| Mục | Nội dung |
|---|---|
| Actor chính | Chủ trì |
| Service | meeting-service, ai-service, notification-service |
| Ưu tiên | S |
| Kích hoạt | Chủ trì bấm "Tạm dừng ghi" hoặc "Tiếp tục ghi" |
| Tiền điều kiện | Cuộc họp `LIVE` (tạm dừng) hoặc `PAUSED` (tiếp tục) |
| Hậu điều kiện | Trạng thái đổi; mốc tạm dừng và tiếp tục được lưu để hiện trên dòng thời gian phiên âm |

Luồng chính:

1. Chủ trì bấm "Tạm dừng ghi".
2. meeting-service chuyển `LIVE` sang `PAUSED`, lưu mốc, đẩy trạng thái qua notification-service.
3. Mọi desktop nhận trạng thái `PAUSED`, ngừng gửi audio, hiện dải "Đang tạm dừng ghi âm" ở SCR-11.
4. ai-service bỏ mọi khung audio có thời điểm thu sau mốc tạm dừng.
5. Chủ trì bấm "Tiếp tục ghi", meeting-service chuyển `PAUSED` sang `LIVE`, các desktop gửi audio lại.

Luồng thay thế:

- A1. Giám sát khi tạm dừng: focus engine trên desktop tạm ngừng đếm tín hiệu trong lúc `PAUSED`. Thời gian tạm dừng không tính vào báo cáo tập trung.
- A2. Họp trong MeetMate: tạm dừng chỉ ngừng phiên âm. Mọi người vẫn nghe, thấy nhau và chia sẻ màn hình được. Desktop ghi rõ điều này ở dải tạm dừng.

Ngoại lệ:

- E1. Không phải chủ trì: `FORBIDDEN` (403).
- E2. Trạng thái không hợp lệ: `INVALID_STATE` (409).

Quy tắc nghiệp vụ: BR-MEET-08 tính cả thời gian `PAUSED`.

Màn hình: SCR-11.

---

## UC-MEET-08. Đánh dấu thời điểm quan trọng

| Mục | Nội dung |
|---|---|
| Actor chính | Người tham gia |
| Service | meeting-service |
| Ưu tiên | C |
| Kích hoạt | Người tham gia bấm "Đánh dấu" ở SCR-11 hoặc phím tắt `Ctrl+Shift+B` |
| Tiền điều kiện | Cuộc họp `LIVE`; người dùng `JOINED` |
| Hậu điều kiện | Có `meeting_bookmarks` gồm người tạo, mốc thời gian tính từ `started_at`, ghi chú |

Luồng chính:

1. Người tham gia bấm "Đánh dấu", nhập ghi chú tùy chọn (tối đa 200 ký tự).
2. meeting-service lưu bookmark.
3. Bookmark hiện trên dòng thời gian ở SCR-11 và SCR-12 cho mọi người tham gia.
4. Khi tạo tóm tắt, ai-service đưa bookmark vào prompt để LLM chú ý các đoạn quanh mốc đó (UC-SUM-01).

Luồng thay thế: người tạo xóa được bookmark của mình trước khi cuộc họp kết thúc.

Ngoại lệ: cuộc họp không `LIVE`: `INVALID_STATE` (409). Tối đa 100 bookmark một cuộc họp: `BOOKMARK_LIMIT_REACHED` (409).

Màn hình: SCR-11, SCR-12.

---

## UC-MEET-09. Kết thúc cuộc họp

| Mục | Nội dung |
|---|---|
| Actor chính | Chủ trì |
| Actor phụ | Scheduler (tự kết thúc theo BR-MEET-08) |
| Service | meeting-service; ai-service, focus-service, notification-service nhận sự kiện |
| Ưu tiên | M |
| Kích hoạt | Chủ trì bấm "Kết thúc cuộc họp" |
| Tiền điều kiện | Cuộc họp `LIVE` hoặc `PAUSED` |
| Hậu điều kiện | Cuộc họp `ENDED`, có `ended_at`; phát `meeting.ended`; desktop ngừng gửi audio và kết thúc phiên giám sát |

Luồng chính:

1. Chủ trì bấm "Kết thúc cuộc họp". Desktop xác nhận: ghi âm sẽ dừng với mọi người và AI bắt đầu tạo biên bản.
2. meeting-service chuyển sang `ENDED`, lưu `ended_at`, chuyển mọi người `JOINED` sang `LEFT`, ghi outbox `meeting.ended`. Payload gồm `teamId`, chế độ LLM đã chụp, chương trình họp, danh sách người tham gia kèm tên hiển thị, bookmark, mốc tạm dừng.
3. notification-service đẩy trạng thái `ENDED`; các desktop đóng `/ws/audio`, kết thúc phiên giám sát, chuyển sang màn hình "Cuộc họp đã kết thúc, AI đang tạo biên bản".
4. ai-service bắt đầu xử lý sau họp (UC-SUM-01, UC-TASK-01).
5. focus-service tổng hợp báo cáo (UC-FOCUS-05).
6. Nếu họp trong MeetMate: sau khi lưu, meeting-service báo LiveKit đóng phòng gọi. LiveKit lỗi thì chỉ ghi log và thử lại, cuộc họp vẫn `ENDED`; desktop cũng tự ngắt khi nhận trạng thái.

Luồng thay thế:

- A1. Tự kết thúc: scheduler của meeting-service tìm cuộc họp `LIVE` hoặc `PAUSED` quá V07, làm bước 2 đến 5 với lý do `MAX_DURATION`. Chủ trì nhận thông báo trước 10 phút.
- A2. Chủ trì mất kết nối: cuộc họp vẫn `LIVE`. Người tham gia khác vẫn gửi audio. Chủ trì vào lại và kết thúc như luồng chính, hoặc A1 xảy ra.
- A3. Chủ trì rời nhóm hoặc bị xóa khỏi nhóm (UC-TEAM-04, UC-TEAM-05): meeting-service làm bước 2 đến 5 với lý do `HOST_REMOVED`. Cuộc họp `SCHEDULED` của chủ trì đó bị hủy như UC-MEET-02 A1.

Ngoại lệ:

- E1. Không phải chủ trì: `FORBIDDEN` (403).
- E2. Cuộc họp đã `ENDED` (bấm lặp): trả 200 với trạng thái hiện tại.

Quy tắc nghiệp vụ: BR-MEET-08.

Màn hình: SCR-11.

---

## UC-MEET-10. Nhập file ghi âm có sẵn để xử lý

| Mục | Nội dung |
|---|---|
| Actor chính | Chủ trì (thành viên nhóm tạo cuộc họp nhập) |
| Service | meeting-service, ai-service |
| Ưu tiên | S |
| Kích hoạt | Người dùng bấm "Nhập file ghi âm" ở SCR-08 |
| Tiền điều kiện | Người dùng là thành viên nhóm |
| Hậu điều kiện | Cuộc họp `capture_mode = IMPORT` trạng thái `ENDED`; file lưu ở MinIO; phát `meeting.ended` để ai-service xử lý |

Dữ liệu vào: nhóm, tiêu đề, thời gian cuộc họp thật diễn ra, người tham gia (chọn từ thành viên nhóm, tùy chọn), chương trình họp (tùy chọn), file audio theo V08, ô xác nhận "Tôi đã được những người trong file ghi âm đồng ý cho xử lý".

Luồng chính:

1. Người dùng nhập thông tin, chọn file, tích ô xác nhận và bấm "Tải lên".
2. Desktop xin ai-service một phiên tải lên, rồi tải file theo từng phần và hiện tiến độ.
3. ai-service kiểm định dạng và thời lượng, lưu file vào MinIO, trả `recordingId`.
4. Desktop gửi meeting-service yêu cầu tạo cuộc họp `IMPORT` kèm `recordingId`.
5. meeting-service gọi ai-service qua `/internal` kiểm bản ghi thuộc người dùng này và đã sẵn sàng. Sau đó service tạo cuộc họp thẳng ở `ENDED`, chụp cài đặt nhóm như UC-MEET-01, ghi outbox `meeting.ended`.
6. ai-service phiên âm toàn bộ file, tách người nói bằng pyannote, rồi chạy UC-SUM-01 và UC-TASK-01.
7. Chủ trì gán tên người nói ở UC-TRANS-04. Biên bản dùng nhãn "Người nói 1", "Người nói 2" tới khi được gán tên.

Luồng thay thế:

- A1. Tải lên bị ngắt (bước 2): desktop tiếp tục từ phần đã tải. Sau 24 giờ chưa tải xong, ai-service xóa các phần đã nhận.

Ngoại lệ:

- E1. Sai định dạng, quá dung lượng hoặc quá thời lượng: `INVALID_AUDIO_FILE` (400) kèm lý do.
- E2. Chưa tích ô xác nhận: `CONSENT_REQUIRED` (400).
- E3. File hỏng, không đọc được audio (bước 3): `INVALID_AUDIO_FILE` (400). Không có cuộc họp nào được tạo.
- E4. `recordingId` không thuộc người dùng hoặc chưa sẵn sàng (bước 5): `RECORDING_NOT_READY` (409).

Quy tắc nghiệp vụ: BR-MEET-03. Cuộc họp nhập không có giám sát tập trung.

Màn hình: SCR-20.
