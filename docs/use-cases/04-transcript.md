# Use case nhóm Phiên âm

Service chính: ai-service. STT tự host bằng faster-whisper (C03). Một đoạn phiên âm (`transcript_segments`) gồm người nói, mốc bắt đầu và kết thúc tính từ `started_at` của cuộc họp, văn bản, độ tin cậy.

Quy tắc dùng chung của nhóm:

| Mã | Quy tắc |
|---|---|
| BR-TRANS-01 | Ở `PER_DEVICE`, người nói của một đoạn là chủ tài khoản đã mở luồng audio. Client không gửi được người nói (P4). |
| BR-TRANS-02 | Ở `HOST_LOOPBACK`, `ROOM`, `IMPORT`, người nói là nhãn do pyannote gán (`SPEAKER_1`, `SPEAKER_2`...) tới khi chủ trì gán tên (UC-TRANS-04). Ở `HOST_LOOPBACK`, desktop đã trộn mic và âm thanh hệ thống thành một kênh mono. Giọng chủ trì cũng mang nhãn tới khi được gán tên theo C02. |
| BR-TRANS-03 | Người được xem phiên âm theo V10: người được mời vào cuộc họp, trừ trạng thái `REMOVED`. |
| BR-TRANS-04 | Phiên âm bị xóa theo thời gian lưu đã chụp vào cuộc họp (C13). Audio bị xóa sau thời hạn admin cấu hình, mặc định 7 ngày (C13). |
| BR-TRANS-05 | ai-service không log văn bản phiên âm và không log audio (P13). |

---

## UC-TRANS-01. Phiên âm trực tiếp, hiển thị theo người nói

| Mục | Nội dung |
|---|---|
| Actor chính | Hệ thống (ai-service) |
| Actor phụ | Người tham gia (người nói và người xem) |
| Service | ai-service, meeting-service (kiểm quyền), notification-service (đẩy realtime) |
| Ưu tiên | M |
| Kích hoạt | Desktop của người tham gia mở `/ws/audio` khi cuộc họp `LIVE` (UC-MEET-05 bước 5) |
| Tiền điều kiện | Cuộc họp `LIVE`; người mở luồng đang `JOINED` và đã đồng ý điều khoản; máy này được phép gửi audio theo chế độ thu âm |
| Hậu điều kiện | Audio được lưu theo từng khúc vào MinIO; các đoạn phiên âm đã chốt được lưu và phát `transcript.segment-finalized`; mọi người tham gia thấy đoạn mới trên SCR-11 |

Luồng chính:

1. Desktop mở `/ws/audio?meetingId=...` và gửi frame đầu tiên chứa access token.
2. ai-service xác minh JWT, gọi meeting-service qua `/internal` kiểm cuộc họp `LIVE`, người dùng `JOINED`, đã đồng ý, máy được phép gửi audio.
3. Desktop thu mic ở 16 kHz mono (bật khử vọng, khử ồn), gửi khung audio nhị phân. Mỗi khung có số thứ tự và thời điểm thu.
4. ai-service bỏ khung trùng số thứ tự, ghép khung thành khúc, lưu khúc vào MinIO.
5. ai-service chạy VAD để tìm đoạn có tiếng nói, chạy STT trên đoạn đang nói và gửi bản tạm về đúng người gửi qua `/ws/audio`.
6. Desktop người nói hiện bản tạm bằng chữ mờ ở SCR-11.
7. Khi người nói ngừng (VAD báo im lặng), ai-service chốt đoạn: lưu `transcript_segments`, ghi outbox `transcript.segment-finalized`.
8. notification-service đẩy đoạn lên `/topic/meetings/{id}/transcript`.
9. Mọi desktop trong phòng thêm đoạn vào khung phiên âm: tên người nói, giờ, văn bản.

Luồng thay thế:

- A1. Mất mạng ngắn (bước 3): desktop giữ audio trong bộ đệm theo V09, nối lại ở bước 1, gửi tiếp từ số thứ tự chưa được xác nhận. Đầy bộ đệm thì bỏ audio cũ nhất và hiện "Mất một phần âm thanh".
- A2. Tắt mic MeetMate (UC-MEET-05, A5): desktop ngừng gửi khung. ai-service coi là im lặng.
- A3. Tạm dừng (UC-MEET-07): desktop ngừng gửi; ai-service bỏ khung có thời điểm thu sau mốc tạm dừng.
- A4. Tiếng lọt giữa các mic (`PER_DEVICE`, C02): khi chốt đoạn ở bước 7, ai-service so với các đoạn của người khác có thời gian chồng lên. Hai đoạn trùng nội dung quá ngưỡng thì giữ đoạn có độ tin cậy cao hơn, đánh dấu đoạn còn lại `DUPLICATE` và không phát.
- A5. Chế độ `HOST_LOOPBACK`, `ROOM`: ai-service chạy tách người nói theo cửa sổ thời gian và gán nhãn `SPEAKER_n` (BR-TRANS-02). Nhãn có thể được gán lại sau họp khi chạy tách người nói trên toàn bộ audio.
- A6. Người xem vào phòng muộn: khi mở SCR-11, desktop gọi REST lấy các đoạn đã chốt từ đầu cuộc họp, rồi nhận đoạn mới qua STOMP.
- A7. STT chậm hơn thời gian thực (máy STT quá tải): ai-service vẫn lưu audio, xếp hàng các đoạn chờ phiên âm. Desktop hiện "Phiên âm đang chậm". Phần còn thiếu được phiên âm ở bước xử lý sau họp (UC-SUM-01).

Ngoại lệ:

- E1. JWT sai hoặc hết hạn (bước 2): ai-service đóng kết nối với mã `UNAUTHORIZED`. Desktop làm mới token rồi mở lại.
- E2. Không đủ điều kiện gửi audio (bước 2): đóng kết nối với `CONSENT_REQUIRED`, `INVALID_STATE` hoặc `AUDIO_SOURCE_NOT_ALLOWED`.
- E3. Cuộc họp kết thúc trong lúc gửi: ai-service đóng kết nối với `MEETING_ENDED`, nhận nốt khung có thời điểm thu trước `ended_at`.
- E4. Người dùng bị xóa khỏi nhóm trong lúc họp (UC-TEAM-04, E4): ai-service đóng kết nối với `FORBIDDEN`.
- E5. MinIO lỗi (bước 4): ai-service giữ khúc trong bộ nhớ, thử lại có backoff. Quá giới hạn bộ nhớ thì đóng kết nối với `AI_SERVICE_UNAVAILABLE`, desktop thử lại.

Quy tắc nghiệp vụ: BR-TRANS-01, BR-TRANS-02, BR-TRANS-05.

Màn hình: SCR-11.

---

## UC-TRANS-02. Xem lại bản phiên âm, nghe lại đoạn audio

| Mục | Nội dung |
|---|---|
| Actor chính | Người tham gia |
| Service | ai-service, meeting-service (kiểm quyền) |
| Ưu tiên | M |
| Kích hoạt | Người dùng mở "Phiên âm" của một cuộc họp `ENDED` ở SCR-08 |
| Tiền điều kiện | Người dùng được xem theo BR-TRANS-03; phiên âm chưa bị xóa |
| Hậu điều kiện | Không thay đổi dữ liệu |

Luồng chính:

1. Desktop gọi ai-service lấy các đoạn phiên âm của cuộc họp, phân trang theo mốc thời gian.
2. ai-service kiểm quyền qua meeting-service, trả các đoạn không mang nhãn `DUPLICATE`.
3. SCR-12 hiện phiên âm theo dòng thời gian: tên người nói, mốc giờ, văn bản, bookmark, mốc tạm dừng. Đoạn có độ tin cậy thấp được tô màu nhạt.
4. Người dùng bấm vào một đoạn để nghe lại.
5. ai-service trả link tải audio có thời hạn ngắn (5 phút) cho đúng khoảng thời gian của đoạn đó. Desktop phát audio.

Luồng thay thế:

- A1. Lọc theo người nói: chọn một hoặc nhiều người nói để chỉ hiện đoạn của họ.
- A2. Từ biên bản hoặc công việc: người dùng bấm link bằng chứng (UC-SUM-02, UC-TASK-08), SCR-12 mở và cuộn tới đoạn đó.
- A3. Sao chép phiên âm: người dùng chọn "Sao chép toàn bộ" để lấy văn bản dạng `[giờ] Tên: nội dung`.

Ngoại lệ:

- E1. Không được xem: `NOT_FOUND` (404).
- E2. Audio đã bị xóa theo C13 (bước 5): `AUDIO_EXPIRED` (410). Desktop ẩn nút nghe lại và hiện ngày audio đã bị xóa.
- E3. Phiên âm đã bị xóa: `TRANSCRIPT_EXPIRED` (410). Biên bản đã phát hành và trích đoạn trong công việc vẫn còn.

Quy tắc nghiệp vụ: BR-TRANS-03, BR-TRANS-04.

Màn hình: SCR-12.

---

## UC-TRANS-03. Tìm kiếm trong bản phiên âm

| Mục | Nội dung |
|---|---|
| Actor chính | Người tham gia |
| Service | ai-service |
| Ưu tiên | S |
| Kích hoạt | Người dùng nhập từ khóa vào ô tìm kiếm ở SCR-12 |
| Tiền điều kiện | Như UC-TRANS-02 |
| Hậu điều kiện | Không thay đổi dữ liệu |

Luồng chính:

1. Người dùng nhập từ khóa (2 đến 100 ký tự).
2. ai-service tìm trong các đoạn của cuộc họp, không phân biệt hoa thường và không phân biệt dấu tiếng Việt ("bao cao" khớp "báo cáo").
3. Desktop tô đậm chỗ khớp, hiện số kết quả và nút chuyển tới kết quả trước, sau.

Luồng thay thế:

- A1. Tìm trên mọi cuộc họp của một nhóm: ở SCR-06, người dùng tìm trên mọi cuộc họp mình được xem trong nhóm. Kết quả nhóm theo cuộc họp, mỗi kết quả mở SCR-12 tại đoạn khớp.

Ngoại lệ: không có kết quả thì hiện trạng thái rỗng.

Quy tắc nghiệp vụ: BR-TRANS-03.

Màn hình: SCR-12, SCR-06.

---

## UC-TRANS-04. Sửa lỗi phiên âm, gán tên người nói

| Mục | Nội dung |
|---|---|
| Actor chính | Chủ trì |
| Service | ai-service, meeting-service |
| Ưu tiên | C |
| Kích hoạt | Chủ trì bấm "Sửa" ở một đoạn, hoặc "Gán người nói" ở SCR-12 |
| Tiền điều kiện | Cuộc họp `ENDED`; người thao tác là chủ trì; phiên âm chưa bị xóa |
| Hậu điều kiện | Đoạn được sửa lưu lịch sử (văn bản cũ, người sửa, thời điểm); nhãn người nói được ánh xạ sang người tham gia hoặc tên khách |

Luồng chính (gán người nói):

1. SCR-12 liệt kê các nhãn `SPEAKER_n`, mỗi nhãn kèm vài đoạn mẫu để nghe.
2. Chủ trì chọn cho mỗi nhãn một người tham gia, hoặc nhập tên khách (2 đến 50 ký tự) cho người không có tài khoản.
3. ai-service lưu ánh xạ. Mọi đoạn mang nhãn đó hiện tên mới.
4. Nếu biên bản còn `DRAFT`, desktop gợi ý tạo lại tóm tắt (UC-SUM-04) để tên đúng có trong biên bản và người phụ trách công việc.

Luồng thay thế:

- A1. Sửa văn bản một đoạn: chủ trì sửa và bấm "Lưu". ai-service lưu văn bản mới, giữ văn bản cũ trong lịch sử. Đoạn đã sửa có nhãn "Đã sửa".
- A2. Sửa người nói của một đoạn riêng lẻ: chủ trì chọn người nói khác cho đoạn đó, không đổi ánh xạ của nhãn.

Ngoại lệ:

- E1. Không phải chủ trì: `FORBIDDEN` (403).
- E2. Người được chọn không phải người tham gia của cuộc họp: `NOT_A_PARTICIPANT` (400).
- E3. Sửa đồng thời: `CONCURRENT_UPDATE` (409).

Quy tắc nghiệp vụ: sửa phiên âm không tự tạo lại biên bản và không sửa công việc đã có.

Màn hình: SCR-12.
