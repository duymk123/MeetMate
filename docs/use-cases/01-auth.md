# Use case nhóm Tài khoản

Service chính: auth-service, làm facade cho Keycloak (mục 12.2 COMMON-ARCHITECTURE). Desktop giữ phiên theo C08: main process lưu refresh token đã mã hóa bằng `safeStorage`, renderer chỉ giữ access token trong bộ nhớ.

Quy tắc dùng chung của nhóm:

| Mã | Quy tắc |
|---|---|
| BR-AUTH-01 | Mật khẩu chỉ đi qua auth-service tới Keycloak. auth-service và desktop không lưu, không log mật khẩu. |
| BR-AUTH-02 | Email là định danh đăng nhập, không phân biệt hoa thường, lưu dạng chữ thường. Mỗi email một tài khoản. |
| BR-AUTH-03 | Chính sách mật khẩu theo V02. Keycloak kiểm, auth-service dịch lỗi sang `WEAK_PASSWORD`. |
| BR-AUTH-04 | OTP theo V01. OTP lưu dạng hash, dùng một lần. |
| BR-AUTH-05 | Phản hồi của các thao tác nhận email (gửi OTP quên mật khẩu) không cho biết email có tài khoản hay không. |
| BR-AUTH-06 | Refresh token xoay vòng mỗi lần làm mới. Token cũ dùng lại bị từ chối và phiên đó bị thu hồi. |

---

## UC-AUTH-01. Đăng ký tài khoản bằng email và OTP

| Mục | Nội dung |
|---|---|
| Actor chính | Khách |
| Actor phụ | Keycloak, SMTP |
| Service | auth-service. Email OTP do auth-service gửi thẳng qua SMTP, không qua Kafka, để báo lỗi gửi ngay cho khách (E8) |
| Ưu tiên | M |
| Kích hoạt | Khách bấm "Tạo tài khoản" ở SCR-01 |
| Tiền điều kiện | Desktop kết nối được Gateway |
| Hậu điều kiện | Có user trong Keycloak với `email_verified = true`, role `USER`; có bản ghi `user_profiles` khóa theo `keycloak_sub`; phát `user.registered`; khách được đăng nhập luôn |

Dữ liệu vào:

| Trường | Ràng buộc |
|---|---|
| Email | Bắt buộc, đúng định dạng, tối đa 254 ký tự |
| Họ tên | Bắt buộc, 2 đến 100 ký tự |
| Tên hiển thị | Tùy chọn, 2 đến 50 ký tự; để trống thì lấy họ tên. Đây là tên AI dùng để nhận ra người nói và người được giao việc |
| Mật khẩu, nhập lại mật khẩu | Bắt buộc, theo V02, hai ô khớp nhau |
| OTP | 6 chữ số |

Luồng chính:

1. Khách nhập email và bấm "Gửi mã".
2. auth-service kiểm email chưa có tài khoản, sinh OTP, lưu hash và gửi email chứa OTP.
3. Desktop chuyển sang bước nhập OTP, hiện đồng hồ đếm ngược thời gian gửi lại.
4. Khách nhập OTP.
5. auth-service kiểm OTP, trả `verificationToken` gắn với email, hiệu lực 15 phút.
6. Khách nhập họ tên, tên hiển thị, mật khẩu và bấm "Tạo tài khoản".
7. auth-service kiểm `verificationToken`, tạo user ở Keycloak (đặt `email_verified = true`, gán role `USER`), tạo `user_profiles`, ghi outbox `user.registered`.
8. auth-service đăng nhập thay khách (password grant) và trả access token, refresh token.
9. Main process lưu refresh token, desktop chuyển tới SCR-05.

Luồng thay thế:

- A1. Gửi lại mã (bước 3): sau 60 giây khách bấm "Gửi lại". OTP cũ mất hiệu lực, quay về bước 2.
- A2. Đổi email (bước 3 hoặc 4): khách bấm "Đổi email", quay về bước 1.
- A3. Có lời mời nhóm chờ (sau bước 9): email này có lời mời nhóm còn hạn (UC-TEAM-02), SCR-05 hiện các lời mời để khách chấp nhận.

Ngoại lệ:

- E1. Email đã có tài khoản (bước 2): trả `EMAIL_ALREADY_REGISTERED` (409). Desktop gợi ý đăng nhập hoặc quên mật khẩu.
- E2. Gửi quá giới hạn (bước 2): trả `OTP_RATE_LIMITED` (429) kèm thời gian chờ.
- E3. OTP sai (bước 5): trả `OTP_INVALID` (400) kèm số lần còn lại. Sai đến lần thứ 5 thì OTP bị hủy, trả `OTP_ATTEMPTS_EXCEEDED`, khách phải gửi mã mới.
- E4. OTP hết hạn (bước 5): trả `OTP_EXPIRED` (400).
- E5. `verificationToken` hết hạn hoặc không khớp (bước 7): trả `VERIFICATION_EXPIRED` (400), quay về bước 1.
- E6. Mật khẩu yếu (bước 7): trả `WEAK_PASSWORD` (400).
- E7. Keycloak lỗi (bước 7): trả `IDENTITY_PROVIDER_UNAVAILABLE` (503). Không tạo `user_profiles` khi chưa tạo được user Keycloak.
- E8. SMTP lỗi (bước 2): trả `EMAIL_DELIVERY_FAILED` (503), OTP không được tính vào giới hạn gửi.

Quy tắc nghiệp vụ: BR-AUTH-01 đến 04.

Màn hình: SCR-02.

---

## UC-AUTH-02. Đăng nhập

| Mục | Nội dung |
|---|---|
| Actor chính | Khách |
| Actor phụ | Keycloak |
| Service | auth-service |
| Ưu tiên | M |
| Kích hoạt | Khách mở desktop khi chưa có phiên, hoặc bấm "Đăng nhập" |
| Tiền điều kiện | Có tài khoản, tài khoản không bị admin khóa |
| Hậu điều kiện | Main process giữ refresh token đã mã hóa; renderer có access token; desktop mở kết nối STOMP `/ws/realtime` |

Dữ liệu vào: email, mật khẩu, ô "Giữ đăng nhập trên máy này" (mặc định bật).

Luồng chính:

1. Khách nhập email, mật khẩu và bấm "Đăng nhập".
2. Renderer gửi thông tin qua IPC cho main process. Main process gọi endpoint đăng nhập dành cho desktop (C08).
3. auth-service gọi Keycloak password grant bằng client confidential.
4. auth-service trả access token, thời hạn và refresh token trong body.
5. Main process mã hóa refresh token bằng `safeStorage` và lưu ra đĩa, đưa access token cho renderer.
6. Renderer gọi lấy hồ sơ (`/api/v1/me`), lưu vào session store.
7. Desktop mở STOMP `/ws/realtime` và chuyển tới SCR-05 hoặc màn hình đang dở trước đó.

Luồng thay thế:

- A1. Tự đăng nhập khi mở app: main process có refresh token cũ thì gọi refresh. Thành công thì bỏ qua bước 1 đến 4. Thất bại thì xóa token và hiện SCR-01.
- A2. Không giữ đăng nhập (bước 5): main process chỉ giữ refresh token trong bộ nhớ, không ghi ra đĩa. Đóng app là mất phiên.
- A3. Access token sắp hết hạn: main process làm mới trước 60 giây (mục "Phiên đăng nhập" của desktop.md); nhiều yêu cầu làm mới cùng lúc được gộp thành một (mục 17.2 COMMON-ARCHITECTURE).

Ngoại lệ:

- E1. Sai email hoặc mật khẩu: `INVALID_CREDENTIALS` (401). Desktop không nói rõ sai trường nào.
- E2. Bị khóa tạm do sai nhiều lần (V03): `ACCOUNT_TEMPORARILY_LOCKED` (423).
- E3. Bị admin khóa: `ACCOUNT_DISABLED` (403).
- E4. `safeStorage` không dùng được trên máy (bước 5): main process giữ token trong bộ nhớ như A2 và báo "Máy này không lưu được phiên đăng nhập".
- E5. Keycloak lỗi: `IDENTITY_PROVIDER_UNAVAILABLE` (503).

Quy tắc nghiệp vụ: BR-AUTH-01, BR-AUTH-06.

Màn hình: SCR-01.

---

## UC-AUTH-03. Đăng xuất

| Mục | Nội dung |
|---|---|
| Actor chính | Người dùng |
| Actor phụ | Keycloak |
| Service | auth-service |
| Ưu tiên | M |
| Kích hoạt | Người dùng chọn "Đăng xuất" ở menu tài khoản hoặc khay hệ thống |
| Tiền điều kiện | Đang đăng nhập |
| Hậu điều kiện | Phiên Keycloak kết thúc; refresh token bị xóa khỏi máy; desktop không còn thu âm, không còn giám sát, đã đóng mọi WebSocket |

Luồng chính:

1. Người dùng chọn "Đăng xuất".
2. Main process gửi refresh token tới endpoint đăng xuất của auth-service.
3. auth-service kết thúc phiên ở Keycloak.
4. Main process xóa refresh token khỏi đĩa và bộ nhớ.
5. Renderer xóa access token, xóa cache dữ liệu không công khai, đóng STOMP.
6. Desktop hiện SCR-01.

Luồng thay thế:

- A1. Đang trong cuộc họp `LIVE` (bước 1): desktop hỏi xác nhận "Bạn sẽ rời cuộc họp và ngừng gửi âm thanh". Đồng ý thì chạy rời cuộc họp (UC-MEET-05, A3), dừng phiên giám sát, rồi tiếp bước 2.

Ngoại lệ:

- E1. Mất mạng hoặc auth-service lỗi (bước 2, 3): desktop vẫn làm bước 4 đến 6. Phiên Keycloak tự hết theo thời hạn.

Quy tắc nghiệp vụ: không có.

Màn hình: menu tài khoản, SCR-01.

---

## UC-AUTH-04. Quên và đặt lại mật khẩu

| Mục | Nội dung |
|---|---|
| Actor chính | Khách |
| Actor phụ | Keycloak, SMTP |
| Service | auth-service |
| Ưu tiên | S |
| Kích hoạt | Khách bấm "Quên mật khẩu" ở SCR-01 |
| Tiền điều kiện | Không có |
| Hậu điều kiện | Mật khẩu mới được đặt ở Keycloak; mọi phiên cũ của tài khoản bị thu hồi |

Luồng chính:

1. Khách nhập email và bấm "Gửi mã".
2. auth-service luôn trả thành công. Nếu email có tài khoản đang hoạt động, service sinh OTP và gửi email.
3. Khách nhập OTP.
4. auth-service kiểm OTP, trả `resetToken` hiệu lực 15 phút.
5. Khách nhập mật khẩu mới hai lần.
6. auth-service kiểm `resetToken`, đặt mật khẩu qua Keycloak admin API, thu hồi mọi phiên của user.
7. Desktop báo thành công và chuyển về SCR-01.

Luồng thay thế: A1, A2 như UC-AUTH-01.

Ngoại lệ:

- E1. OTP sai, hết hạn, quá số lần: như E3, E4 của UC-AUTH-01. Vì BR-AUTH-05, email không có tài khoản cũng nhận `OTP_INVALID` ở bước 4.
- E2. Mật khẩu mới yếu: `WEAK_PASSWORD` (400).
- E3. `resetToken` hết hạn: `VERIFICATION_EXPIRED` (400).
- E4. Tài khoản bị admin khóa: bước 2 không gửi email, như email không tồn tại.

Quy tắc nghiệp vụ: BR-AUTH-02 đến 05.

Màn hình: SCR-03.

---

## UC-AUTH-05. Xem và cập nhật hồ sơ

| Mục | Nội dung |
|---|---|
| Actor chính | Người dùng |
| Actor phụ | Keycloak (đổi mật khẩu) |
| Service | auth-service |
| Ưu tiên | M |
| Kích hoạt | Người dùng mở SCR-04 |
| Tiền điều kiện | Đang đăng nhập |
| Hậu điều kiện | `user_profiles` cập nhật; tên hiển thị mới dùng cho các cuộc họp tạo sau đó |

Dữ liệu vào:

| Trường | Ràng buộc |
|---|---|
| Họ tên | 2 đến 100 ký tự |
| Tên hiển thị | 2 đến 50 ký tự |
| Ảnh đại diện | png hoặc jpg, tối đa 2 MB |
| Email | Chỉ xem, không sửa ở giai đoạn đầu |

Luồng chính:

1. Desktop tải hồ sơ và hiện thông tin.
2. Người dùng sửa họ tên, tên hiển thị hoặc ảnh đại diện, bấm "Lưu".
3. auth-service kiểm dữ liệu, cập nhật `user_profiles` theo `version`.
4. Desktop cập nhật session store và báo đã lưu.

Luồng thay thế:

- A1. Đổi mật khẩu: người dùng nhập mật khẩu hiện tại và mật khẩu mới. auth-service xác minh mật khẩu hiện tại qua Keycloak, đặt mật khẩu mới, thu hồi các phiên khác (giữ phiên hiện tại).

Ngoại lệ:

- E1. Ảnh sai định dạng hoặc quá lớn: `INVALID_AVATAR` (400).
- E2. Sửa đồng thời từ hai máy: `CONCURRENT_UPDATE` (409), desktop tải lại.
- E3. Mật khẩu hiện tại sai (A1): `INVALID_CREDENTIALS` (401). Mật khẩu mới yếu: `WEAK_PASSWORD`.

Quy tắc nghiệp vụ:

| Mã | Quy tắc |
|---|---|
| BR-AUTH-07 | Danh sách người tham gia của cuộc họp lưu tên hiển thị tại thời điểm người đó được mời. Đổi tên sau đó không sửa phiên âm và biên bản cũ. |

Màn hình: SCR-04.
