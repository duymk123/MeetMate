# Tiến độ desktop-app

| Mục | Nội dung |
|---|---|
| Người phụ trách khung | Trường |
| Nhánh | `dev/truong` |
| Tài liệu | [desktop.md](../docs/architecture/desktop.md), [focus-engine.md](../docs/architecture/focus-engine.md), mục 17 [COMMON-ARCHITECTURE.md](../COMMON-ARCHITECTURE.md) |

Khung desktop đã có (NEN-DESK-01). Phiên đăng nhập và API client đã có (NEN-DESK-02). Realtime, thông báo Windows, khay, deep link đã có (NEN-DESK-03). Cách gắn màn hình mới, gọi API, gọi đăng nhập, nghe realtime, gửi audio ở [AGENTS.md](AGENTS.md).

File này ghi phần code đã làm của khung desktop. Mỗi người tự làm màn hình cho use case của mình và ghi tiến độ màn hình ở file TIEN-DO.md của service mình. Link PR, kết quả review và ngày merge vẫn ghi ở file chia việc trên Google Sheet. Cách cập nhật file này ở mục "Cập nhật file tiến độ" của [WORKFLOW.md](../WORKFLOW.md).

Trạng thái dùng chung: `Chưa bắt đầu`, `Đang làm`, `Cần sửa`, `Chờ review`, `Đã merge`, `Tạm hoãn`.

## Việc nền

Việc nền không có dòng riêng trên file chia việc. Người phụ trách theo dõi ở đây.

| Mã | Giai đoạn | Việc | Ưu tiên | Trạng thái |
|---|---|---|---|---|
| NEN-DESK-01 | 1 | Khung desktop-app | M | Đã merge |
| NEN-DESK-02 | 1 | Phiên đăng nhập và API client | M | Đã merge |
| NEN-DESK-03 | 2 | Realtime, thông báo, deep link | M | Đã merge |
| NEN-DESK-04 | 2 | Thu âm và gửi audio | M | Đã merge |
| NEN-DESK-05 | 5 | Đóng gói bộ cài Windows | M | Chưa bắt đầu |

### NEN-DESK-01 Khung desktop-app

Cả nhóm gắn màn hình vào khung này, nên đây là việc chặn nhiều người nhất ở giai đoạn 1.

- [x] Tạo dự án electron-vite với React, React Router, TanStack Query; cấu trúc thư mục theo mục "Cấu trúc thư mục" của desktop.md
- [x] `webPreferences` (`contextIsolation`, `sandbox`, không `nodeIntegration`), CSP, chặn điều hướng, quyền thiết bị, fuses theo mục "Cấu hình bảo mật Electron"
- [x] Layout chung, router, kho state
- [x] Biến `MEETMATE_PROFILE` để chạy hai tài khoản trên một máy
- [x] Script `npm run lint`, `npm run build`, `npm test` (Vitest)
- [x] Hướng dẫn cách thêm một màn hình mới vào khung, để Minh, Duy, Nam tự gắn màn hình

Xong khi `npm --prefix desktop-app run lint` và `run build` qua, app mở được cửa sổ SCR-01 (mốc M1).

### NEN-DESK-02 Phiên đăng nhập và API client

Làm cùng Minh (UC-AUTH-02, UC-AUTH-03 ở auth-service).

- [x] `src/shared/ipc.ts` với các kênh `auth:*`, kiểm tham số bằng Zod; preload công bố `window.meetmate`
- [x] `TokenStore` lưu refresh token bằng `safeStorage` (C08)
- [x] `AuthManager` tự refresh access token có khóa, phát `auth:token-refreshed`, `auth:session-ended`
- [x] API client chung, xử lý `ErrorResponse` theo `code`, `useAction` chống bấm đúp
- [x] Vitest cho schema IPC, khóa refresh, adapter
- [ ] Kiểm với auth-service và Gateway thật (mốc M2), chờ MINH-02, MINH-03 và NEN-GW-02

Xong khi đăng nhập trên desktop qua Gateway được và access token hết hạn giữa chừng thì tự làm mới, người dùng không thấy lỗi (mốc M2).

### NEN-DESK-03 Realtime, thông báo, deep link

Cần hub STOMP của Minh (UC-NOTI-01).

- [x] Client STOMP `/ws/realtime` dùng chung, nối lại theo backoff 1, 2, 4, 8, 16, tối đa 30 giây
- [x] Nối lại được thì báo màn hình (`onResync`) để gọi REST lấy lại trạng thái cuộc họp, phiên âm; khung tự lấy lại số chưa đọc
- [x] Thông báo hệ điều hành, khay hệ thống
- [x] Deep link `meetmate://`, bỏ qua id không phải UUID
- [ ] Kiểm với hub STOMP thật qua Gateway, chờ MINH-16

### NEN-DESK-04 Thu âm và gửi audio

Cần `/ws/audio` của Nam (UC-TRANS-01). Giao thức theo mục "Thu âm" của desktop.md và OpenAPI ai-service.

- [x] Thu mic qua `getUserMedia`, hạ về 16 kHz mono PCM 16 bit bằng AudioWorklet
- [x] Gửi khung 200 ms qua `/ws/audio`, header 12 byte, giữ khung chưa ack tối đa 60 giây (V09)
- [x] Nối lại bằng `resumeFromSeq`, xử lý mã đóng 4401 đến 4503
- [x] Chế độ `HOST_LOOPBACK` lấy thêm âm thanh hệ thống
- [x] Kiểm mic ở phòng chờ (SCR-10)

### NEN-DESK-05 Đóng gói bộ cài Windows

Theo mục "Đóng gói và cập nhật" của desktop.md.

- [ ] electron-builder, bộ cài NSIS x64 cài theo người dùng, `appId` `vn.meetmate.desktop`
- [ ] `electron-updater` qua GitHub Releases
- [ ] Chốt CORS cho bản đóng gói cùng Duy (NEN-GW-04)
- [ ] Cài thử trên máy chưa cài môi trường dev, chạy checklist bảo mật cuối desktop.md

Xong khi bộ cài chạy được trên máy sạch (tiêu chí giai đoạn 5).

## Use case

Mã việc lấy theo file chia việc.

| Mã việc | Use case | Tên | Giai đoạn | Trạng thái | Cần nền |
|---|---|---|---|---|---|
| NAM-04 | UC-TRANS-02 | Xem lại phiên âm và nghe từng đoạn ở SCR-08, SCR-12 | 2 | Đang làm | NEN-DESK-01, NEN-DESK-02, NEN-MEET-02, NEN-AI-03 (audio) |
| NAM-07 | UC-TRANS-03 | Tìm phiên âm theo nhóm và trong cuộc họp ở SCR-06, SCR-12 | 3 | Đang làm | NEN-DESK-01, NEN-DESK-02, NEN-MEET-02 |
| NAM-08 | UC-SUM-01 | Tiến độ xử lý sau họp và lý do lỗi tại SCR-08 | 3 | Đang làm | NAM-08 (ai-service), DUY-14, DUY-15 |
| TRUONG-07 | UC-FOCUS-03 | Nhắc riêng người đang làm việc riêng | 4 | Đã merge | NEN-DESK-01 |

Màn hình của use case khác do người phụ trách use case đó làm, đều cần NEN-DESK-01 và NEN-DESK-02.

## Nhật ký

Thêm dòng mới ở cuối bảng sau mỗi lần code.

| Ngày | Người | Mã | Đã làm |
|---|---|---|---|
| 2026-12-13 | Trường | | Tạo file tiến độ. Chưa có code desktop |
| 2026-12-14 | Trường | NEN-DESK-01 | Khung electron-vite 6: Electron 45, React 19, React Router 8 (hash router), TanStack Query 5, Tailwind 4, shadcn/ui, Vitest 5, ESLint 10, TypeScript 6.0 (typescript-eslint chưa nhận TS 7). Main: `webPreferences` an toàn, sandbox, chặn `will-navigate`, `will-redirect`, webview, cửa sổ mới (chỉ mở `https:` bằng trình duyệt hệ thống), quyền chỉ `media` từ nguồn giao diện, một instance, `MEETMATE_PROFILE` chỉ ở bản chưa đóng gói. CSP tính lúc build trong `tooling/csp.ts`, bản dev nới `'unsafe-inline'` cho react-refresh. Fuses khai trong `electron-builder.yml`. Renderer: `AuthLayout`, `AppLayout`, guard theo phiên và vai trò, store `session`, SCR-01 và SCR-05 giữ chỗ, nút tài khoản dev chỉ ở bản dev. Biến `VITE_*` đọc từ `.env` gốc repo. `postinstall` tải Electron. Hướng dẫn gắn màn hình ở AGENTS.md. Đã chạy: `npm run lint`, `npm test` (29 test), `npm run build`, `npm run build:unpack` rồi đọc fuses của `MeetMate.exe`; chạy thử `run dev`, `run preview` với `MEETMATE_PROFILE=minh` và bản đóng gói, kiểm qua DevTools Protocol: mở SCR-01, `window.require` và `window.process` không tồn tại, script inline bị CSP chặn ở bản build, `window.open` và điều hướng ra ngoài bị chặn, khóa một instance, bản đóng gói bỏ qua `MEETMATE_PROFILE` và `ELECTRON_RENDERER_URL` |
| 2026-12-14 | Nam | MINH-06 | SCR-05 liệt kê nhóm và tạo nhóm, SCR-06 hiện chi tiết. Đã chạy `npm --prefix desktop-app run lint`, `npm --prefix desktop-app test` (30 test) và `npm --prefix desktop-app run build`. Đã kiểm tra gửi lại sau lỗi mạng bằng mock theo OpenAPI. Chờ NEN-DESK-02 để kiểm với phiên đăng nhập thật. |
| 2026-12-14 | Nam | MINH-07 | SCR-06 cho OWNER mời qua email, xem kết quả từng địa chỉ, gửi lại, thu hồi, tạo/sao chép/tắt mã. Đã chạy `npm --prefix desktop-app run lint`, `npm --prefix desktop-app test` (31 test), `npm --prefix desktop-app run build`. Kiểm các thao tác với mock theo OpenAPI. |
| 2026-12-14 | Nam | MINH-08 | SCR-05 hiển thị lời mời gửi cho tôi, chấp nhận, từ chối hoặc nhập mã; tham gia thành công mở SCR-06. Đã chạy `npm --prefix desktop-app run lint`, `npm --prefix desktop-app test` (34 test) và `npm --prefix desktop-app run build`. Đã kiểm hai đường vào SCR-06, từ chối lời mời và hiển thị thời gian chờ 429 bằng mock REST. |
| 2026-12-14 | Nam | MINH-09 | SCR-06 hiển thị danh sách thành viên và cho trưởng nhóm xác nhận xóa hoặc chuyển quyền. Sau khi chuyển quyền, màn hình cập nhật vai trò và ẩn các nút quản lý ngay. Đã chạy `npm --prefix desktop-app run lint`, `npm --prefix desktop-app test` (37 test) và `npm --prefix desktop-app run build`. |
| 2026-12-14 | Nam | NAM-03 | Khung phiên âm SCR-11 tại `/meetings/:meetingId/live` tải REST phân trang, nhận STOMP, ghép dòng theo segmentId và hiển thị bản tạm tại máy nói. Khi ghép NEN-DESK-04, gọi `bindTranscriptAudio(meetingId, socket)` trên socket thu âm. Đã chạy `npm --prefix desktop-app test` (38 test), `npm --prefix desktop-app run lint` và `npm --prefix desktop-app run build`. Test màn hình dùng REST, STOMP và frame audio giả lập. |
| 2026-12-16 | Trường | NEN-DESK-02 | Main: `auth-client` gọi `/auth/desktop/*` qua `net.fetch` kèm `X-Client-Version`; `token-store` ghi `session.bin` bằng `safeStorage` bản async (bản đồng bộ lỗi thời từ Electron 45); `auth-manager` làm mới trước 60 giây với khóa một request, lỗi 4xx xóa phiên, mất mạng thử lại 5, 10, 20, 30 giây; kênh `auth:login`, `auth:access-token`, `auth:logout` kiểm frame gửi và Zod, lỗi trả trong `IpcResult`. Renderer: `lib/api/client.ts` (token trong bộ nhớ, 401 thử lại một lần rồi về SCR-01, `credentials: 'omit'`), `errors.ts` theo `code`, `useAction`, `login`, `logout`, `bootstrapSession`, nút "Đăng xuất" tạm ở `AppLayout`, màn hình "Thử lại" khi mở app lúc mất mạng. Chuyển `teamApiRequest` của Nam sang client chung, giữ câu lỗi riêng của team. Cho quyền ghi clipboard (nút chép mã mời trước đây bị chặn). Sửa desktop.md (bảng IPC, phiên đăng nhập, quyền, `X-Client-Version`) và A3 của UC-AUTH-02 (làm mới trước 60 giây). Đã chạy: `npm run lint`, `npm test` (17 file, 96 test), `npm run build` (preload 1 kB). Chạy thử `run dev` với mock auth theo OpenAPI có xoay vòng refresh token, kiểm qua DevTools Protocol: lỗi `INVALID_CREDENTIALS`, `ACCOUNT_TEMPORARILY_LOCKED`, `VALIDATION_ERROR` (không gọi server); đăng nhập vào SCR-05; tự làm mới hai lần, gọi API sau khi token đầu hết hạn không lỗi; mở lại app tự đăng nhập với một request refresh; `session.bin` mã hóa, không đọc được token; không giữ đăng nhập thì không ghi file; mất mạng lúc mở app hiện "Thử lại", có mạng thì tự vào; đăng xuất xóa file, kể cả khi mất mạng; ghi clipboard `granted`, đọc vẫn bị chặn. Chưa kiểm với auth-service và Gateway thật vì chưa có. Renderer chưa gửi `X-Client-Version`: CORS của Gateway chưa cho header này (báo Duy, NEN-GW-04) |
| 2026-12-18 | Trường | MINH-10 | SCR-06 có nút "Rời nhóm" cho mọi thành viên. Thành viên xác nhận (nêu mất quyền xem dữ liệu nhóm và việc chưa xong mất người phụ trách) rồi gọi `POST /teams/{teamId}/leave`, xong thì về SCR-05, báo đã rời và bỏ cache của nhóm. Trưởng nhóm bấm thì hiện lời nhắc chuyển quyền, không gọi API; server trả `OWNER_CANNOT_LEAVE` thì báo cùng câu. Đã chạy `npm run typecheck`, `npm run lint`, `npm test` (18 file, 99 test), `npm run build`. Kiểm bằng mock REST theo OpenAPI |
| 2026-12-18 | Trường | MINH-11 | SCR-07 `teams/:teamId/settings`, vào từ link "Cài đặt nhóm" ở SCR-06. Tab "Giám sát": bật giám sát, cho phép camera, mức Nhẹ/Vừa/Chặt kèm ngưỡng mặc định, ngoại lệ chọn từ `GET /focus/app-catalog` theo nhóm (ẩn nhóm MEETING), đếm và khóa ô khi đủ 50. Ngoại lệ không còn trong danh mục thì báo và bỏ khi lưu; không tải được danh mục thì báo, có nút tải lại, lưu vẫn gửi nguyên ngoại lệ đang có. Lưu gửi kèm `version`, xong thì báo chỉ áp dụng cho cuộc họp tạo sau; `CONCURRENT_UPDATE` thì tải lại chính sách, `UNKNOWN_APP_CATEGORY` thì tải lại danh mục. Thành viên thường chỉ xem. Thêm `tabs`, `switch`, `radio-group`, `checkbox` của shadcn và `ResizeObserver` giả trong `test/setup.ts` cho Radix. Đã chạy `npm run typecheck`, `npm run lint`, `npm test` (19 file, 106 test), `npm run build`. Kiểm bằng mock REST theo OpenAPI |
| 2026-12-18 | Trường | MINH-12 | SCR-07 tab "AI và lưu trữ": chế độ LLM lấy từ `GET /ai/llm-modes`, chỉ hiện chế độ admin đã bật cộng chế độ nhóm đang dùng; cạnh `EXTERNAL_API` có dòng giải thích phiên âm được gửi tới nhà cung cấp LLM bên ngoài. Không tải được danh sách thì chỉ hiện chế độ đang dùng, có nút tải lại. Thời gian lưu phiên âm 30, 90, 180, 365 ngày; biên bản 180, 365 ngày hoặc không tự xóa (gửi `null`). Giảm thời gian lưu thì hỏi xác nhận, nêu phiên âm hay biên bản sẽ bị xóa sớm hơn. `LLM_MODE_UNAVAILABLE` thì tải lại danh sách chế độ, `CONCURRENT_UPDATE` thì tải lại cài đặt. Thành viên thường chỉ xem. Đã chạy `npm run typecheck`, `npm run lint`, `npm test` (20 file, 114 test), `npm run build`. Kiểm bằng mock REST theo OpenAPI; `/ai/llm-modes` chưa có bên ai-service |
| 2026-12-18 | Trường | MINH-02 | SCR-01 thật thay trang giữ chỗ: email, mật khẩu, ô "Giữ đăng nhập trên máy này" bật sẵn, gửi bằng `login()` của `lib/auth/session-actions.ts` (IPC `auth:login`). Lỗi hiện theo `code`: sai thông tin báo chung (E1), khóa tạm nêu thời gian chờ (E2), máy không lưu được phiên thì vẫn vào app và báo (E4). Nút tài khoản dev giữ trong nhánh `import.meta.env.DEV`. Đã chạy `npm run typecheck`, `npm run lint`, `npm test`, `npm run build`. Kiểm bằng cầu IPC giả (`test/fake-auth-bridge.ts`) và fetch giả; chưa đăng nhập qua Gateway thật |
| 2026-12-18 | Trường | MINH-03 | Menu tài khoản ở đầu trang thay nút đăng xuất tạm: chữ cái đầu của tên, tên hiển thị, email và mục "Đăng xuất" gọi `logout()` (main xóa phiên, gọi `/auth/desktop/logout`, renderer về SCR-01 và xóa cache). Thêm `dropdown-menu` của shadcn. Chưa có: hỏi lại khi đang trong cuộc họp `LIVE` (A1, chờ phòng họp trực tiếp UC-MEET-05, UC-MEET-06) và mục đăng xuất ở khay hệ thống (NEN-DESK-03). Đã chạy `npm run typecheck`, `npm run lint`, `npm test`, `npm run build` |
| 2026-12-18 | Trường | MINH-01 | SCR-02 `/register`, vào từ link "Tạo tài khoản" ở SCR-01. Ba bước: email (gửi `POST /auth/register/otp`; email đã có tài khoản thì gợi ý đăng nhập), mã OTP (đếm ngược gửi lại theo `resendAfterSeconds`, "Gửi lại", "Đổi email", báo số lần còn lại), thông tin tài khoản (họ tên, tên hiển thị không bắt buộc, mật khẩu theo V02, nhập lại). Bước cuối đi qua kênh IPC mới `auth:register` (desktop.md cập nhật bảng IPC): main gọi `POST /auth/register`, giữ phiên như đăng nhập có "Giữ đăng nhập", renderer lấy `GET /me` rồi vào SCR-05. `VERIFICATION_EXPIRED` thì quay về bước email. Đã chạy `npm run typecheck`, `npm run lint`, `npm test`, `npm run build`. Kiểm bằng cầu IPC giả và fetch giả; chưa chạy qua Gateway thật |
| 2026-12-18 | Trường | MINH-04 | SCR-03 `/forgot-password`, vào từ link "Quên mật khẩu?" ở SCR-01 và từ gợi ý khi email đã có tài khoản ở SCR-02. Ba bước dùng lại bước email và OTP của SCR-02; câu báo đã gửi mã viết "nếu email có tài khoản" (BR-AUTH-05). Bước cuối nhập mật khẩu mới hai lần theo V02, gọi `POST /auth/password/reset`, xong thì báo và về SCR-01. `WEAK_PASSWORD` hiện ở ô mật khẩu; `VERIFICATION_EXPIRED` quay về bước email. Đã chạy `npm run typecheck`, `npm run lint`, `npm test` (24 file, 140 test), `npm run build`. Kiểm bằng fetch giả |
| 2026-12-18 | Trường | MINH-05 | SCR-04 `/settings/profile`, mở từ mục "Hồ sơ" của menu tài khoản. Email chỉ xem; sửa họ tên, tên hiển thị kèm `version`, có dòng nhắc AI dùng tên hiển thị để nhận ra người nói (BR-AUTH-07); `CONCURRENT_UPDATE` thì tải lại hồ sơ. Đổi ảnh đại diện: kiểm png, jpg, tối đa 2 MB trước khi gửi multipart `PUT /me/avatar`. Đổi mật khẩu: mật khẩu hiện tại, mật khẩu mới theo V02, nhập lại; `INVALID_CREDENTIALS` báo ở ô mật khẩu hiện tại, `WEAK_PASSWORD` ở ô mật khẩu mới. Lưu xong đầu trang đổi tên và ảnh. API client không lấy token mới, không kết thúc phiên khi 401 mang `INVALID_CREDENTIALS` (desktop.md, "Renderer gặp 401"). CSP `img-src` thêm địa chỉ MinIO từ `VITE_MINIO_PUBLIC_URL` (mặc định `http://localhost:9000`). Đã chạy `npm run typecheck`, `npm run lint`, `npm test` (25 file, 150 test), `npm run build`, kiểm `img-src` trong `out/renderer/index.html`. Kiểm bằng fetch giả |
| 2026-12-19 | Trường | NEN-DESK-03 | Renderer: `lib/realtime` bọc `@stomp/stompjs` 7.5, một kết nối `/ws/realtime` theo phiên (mở khi đăng nhập, đóng khi đăng xuất, ngắt rồi CONNECT lại khi có token mới), nối lại sau 1, 2, 4, 8, 16, 30 giây, nối được thì đăng ký lại mọi destination và gọi `onResync`. Frame `ERROR` `UNAUTHORIZED` thì lần nối sau lấy token mới; `FORBIDDEN` thì bỏ mọi subscription `/topic/meetings/**`, vì frame không ghi subscription nào bị từ chối (cần Minh ghi destination vào frame). `LiveNotifications` trong `AppLayout` nghe `/user/queue/notifications`: cộng số chưa đọc, đẩy số lên khay, hiện thông báo Windows khi cửa sổ không được chọn, theo `osNotification` và A3 (`setActiveMeeting`); nối lại thì tải lại số chưa đọc và danh sách. `RootLayout` mở link từ `link:open`, mở từ thông báo thì đánh dấu đã đọc. Có `useUnreadCount()` cho chuông và SCR-18 (MINH-16). Main: thông báo Windows qua `notify:show` (giữ tham chiếu để nhận click); khay có icon tạm vẽ bằng code, chấm đỏ, tooltip, overlay trên nút taskbar, menu "Mở MeetMate", "Thông báo", "Đăng xuất", "Thoát"; đóng cửa sổ thì ẩn xuống khay; deep link lấy từ argv và `second-instance`, kiểm theo bảng desktop.md bằng `shared/deep-link.ts`; `link-relay` giữ link tới khi trang tải xong. `electron-builder.yml` khai `protocols`, bản dev không ghi registry. `notify:show` và `link:open` thêm `notificationId?` (đã sửa bảng IPC của desktop.md). Xong phần còn lại của MINH-03: mục "Đăng xuất" ở khay, STOMP đóng khi đăng xuất. Đã chạy `npm run typecheck`, `npm run lint`, `npm test` (36 file, 214 test), `npm run build`. Chạy thử app với backend giả (REST và STOMP, access token sống 20 giây): CONNECT kèm token, đổi token thì CONNECT lại và tải lại số chưa đọc, cắt mạng thì nối lại sau 1 giây; cửa sổ thu nhỏ thì có thông báo Windows, cửa sổ đang được chọn thì không; bấm thông báo mở `#/teams/<id>` và gọi `POST /notifications/{id}/read`; instance thứ hai với `meetmate://teams/` mở đúng trang, link sai thì chỉ hiện cửa sổ; đóng cửa sổ thì ẩn, thoát từ main thì thoát hẳn. Chạy thử tìm ra lỗi: đổi hash cũng phát `did-start-loading` mà không có `did-finish-load` sau đó, nên sau lần điều hướng đầu main không gửi `link:open` nữa; đã sửa bằng `link-relay` (dựa vào `did-navigate`) và thêm test. Chưa kiểm: overlay taskbar (máy thử tắt "Show badges on taskbar apps"), bấm menu khay bằng tay (mới có unit test), hub thật (MINH-16). Chưa làm, ngoài checklist: `app:quit-guard` (DUY-07), `powerMonitor`, khởi động cùng Windows |
| 2026-12-19 | Trường | NEN-DESK-04 | Main: kênh `capture:loopback-allow` (kiểm nguồn giao diện và Zod) mở lượt 10 giây cho một lần `getDisplayMedia`; `setDisplayMediaRequestHandler` chỉ đăng ký trên Windows (`platform/win32/loopback.ts`), trả màn hình đầu tiên kèm `audio: 'loopback'`, ngoài lượt hoặc khác nguồn giao diện thì trả `null`; quyền `display-capture` chỉ cấp trong lượt; cửa sổ chính `backgroundThrottling: false`. Renderer: `audio/capture.ts` mở mic (khử vọng, khử ồn, tự chỉnh độ lớn) và loopback, `AudioContext` 16 kHz, dựng không được thì dùng tần số mặc định và worklet tự hạ mẫu; `audio/pcm-worklet.ts` trộn mono, PCM 16 bit, khung 200 ms, mức âm mỗi 50 ms; `lib/realtime/audio-stream.ts` gửi `auth`, kiểm `ready` (khác 16000 Hz, 1 kênh, 200 ms thì dừng `PROTOCOL_MISMATCH`), bộ đệm 300 khung (V09), ack cộng dồn, nối lại sau 1, 2, 4, 8, 16, 30 giây, 4401 lấy token mới, 4403, 4409, 4410, 4429 dừng hẳn, gửi frame `token` khi main làm mới; `audio/session.ts` (`startAudioSession`) đếm `seq` theo cuộc họp trong một lần mở app, tính `capturedAtMs` từ `startedAt`, tạm dừng, tắt mic, tự đóng khi đăng xuất; `audio/devices.ts` lưu mic đã chọn, danh sách mic, `useMicLevel`; `MicLevelMeter`; `audio/clock.ts` ước lệch giờ từ header `Date`; api client thêm `onResponse` để đọc header. Test: `vitest.config.mts` nâng `testTimeout` của renderer lên 15 giây và `test/setup.ts` nâng mức chờ `findBy*` lên 5 giây, vì test luồng màn hình nhóm có lúc hỏng khi chạy song song cả bộ. Đã chạy `npm run typecheck`, `npm run lint`, `npm test` (46 file, 281 test, chạy ba lần liền đều qua), `npm run build`. Chạy thử app với backend giả (`/ws/audio` theo OpenAPI ai-service, ghi khung ra WAV): context chạy đúng 16 kHz với mic thật; khung 3200 mẫu, cách nhau 200 ms (lệch tối đa 8 ms do `currentTime` đi theo từng khối 128 mẫu); `seq` liền, `capturedAtMs` khớp `startedAt`; đóng 4503 thì nối lại sau 1 giây với `resumeFromSeq` bằng ack cuối cộng 1 và gửi lại từ `lastAckSeq` của `ready`, không hụt khung; 4401 thì mở lại; 4410 dừng `MEETING_ENDED`; `ready` 48000 Hz dừng `PROTOCOL_MISMATCH`, không gửi khung; tắt mic và tạm dừng 2 giây chỉ để trống `capturedAtMs`; ẩn cửa sổ xuống khay 10 giây vẫn đủ 5 khung mỗi giây; main làm mới token thì gửi frame `token`; `HOST_LOOPBACK` mở được cả khi không gọi trong lượt bấm, tiếng 1 kHz phát qua loa thu lại đúng 1000 Hz; `getDisplayMedia` ngoài lượt, lần thứ hai trong lượt, sau `meetingId` sai đều bị từ chối; log main không ghi giá trị tham số. Chạy thử tìm ra lỗi: vào lại cùng cuộc họp gửi `resumeFromSeq: 0` dù khung đầu là `seq` kế tiếp; đã sửa (`firstSeq`), thêm test, chạy lại thì báo đúng. WAV ghi lúc thử đã xóa. Chưa kiểm: rút mic giữa họp (mới có unit test), Windows chặn quyền mic (không đổi cài đặt máy thử), `/ws/audio` thật (NAM-03), độ lệch giờ thật (CORS Gateway chưa cho đọc `Date`, cần Duy thêm vào `setExposedHeaders`). Cần Nam xác nhận: `seq` đếm theo `clientSessionId` và cuộc họp, ack cộng dồn; ở `HOST_LOOPBACK` mic và loopback gộp một kênh nên ai-service không tách được đoạn từ mic của chủ trì như BR-TRANS-02. Chưa làm, ngoài checklist: màn hình SCR-10, SCR-11 (Duy dùng các hàm trên), SpeechActivity cho focus engine (TRUONG-06), nút mở cài đặt quyền mic Windows (UC-MEET-05 E5), `powerMonitor` |
| 2026-12-19 | Trường | TRUONG-07 | `lib/focus/engine.ts`: bộ đếm riêng cho S1 đến S4 theo focus-engine.md (Clear, Counting, Nudged, Warned), nhận đồng hồ và mẫu tín hiệu từ ngoài, trả sự kiện nhắc và cảnh báo. `lib/focus/nudges.ts` hiện thông báo Windows và lời nhắc trong app (`components/features/focus/focus-nudges.tsx`), chỉ S4 có nút "Tôi đang nghe". SCR-04 có công tắc "Tiếng chuông khi nhắc", lưu `localStorage`. Kênh `notify:show`: thêm `silent`, `deepLink` thành không bắt buộc (bấm lời nhắc chỉ mở cửa sổ, không rời phòng họp). Đã chạy `npm run lint`, `npm test` (325 test), `npm run build` và mở bản dev với server giả để xem SCR-04, gọi `notify:show`. Chưa có: gắn `FocusNudges` vào SCR-11 (API của DUY-07 đã merge, màn hình chưa có); nguồn tín hiệu cửa sổ, rảnh tay, camera và mở phiên (TRUONG-06); gửi cảnh báo và `confidence` (TRUONG-08) |
| 2026-12-19 | Trường | TRUONG-10, TRUONG-11, TRUONG-12 | SCR-17 `focus/me` và `focus/me/:meetingId`, mục menu "Tập trung của tôi": danh sách cuộc họp từng được giám sát, số liệu của bản thân, xác nhận và giải trình từng cảnh báo. Khối chủ trì xử lý giải trình (`resolve-dispute-form.tsx`) và mục "Cảnh báo của tôi" (`my-warnings-panel.tsx`) là component rời, có test. Đã chạy lint, test, build như dòng trên và mở bản dev với server giả: xem danh sách, chi tiết, gửi giải trình. Chưa có: gắn vào SCR-16 (TRUONG-09) và SCR-11 (màn hình chưa có); chạy với focus-service thật qua Gateway |
| 2026-12-19 | Trường | TRUONG-09 | SCR-16 `meetings/:meetingId/focus-report`: bảng từng người, số giải trình chờ xử lý, cảnh báo trên trục thời gian (`components/features/focus/focus-timeline.tsx`); `/:userId` là chi tiết một người, có form xử lý giải trình của TRUONG-12 khi còn hạn. Hết hạn (410) thì hiện số liệu không tên, đọc từ `ApiError.body`. Đã chạy `npm run typecheck`, `npm run lint`, `npm test` (336 test), `npm run build` và mở bản dev với server giả, xem nền sáng và nền tối. Chưa có: nút mở SCR-16 từ trang chi tiết cuộc họp (màn hình chưa có, hiện vào bằng thông báo hoặc đường dẫn); chạy với focus-service thật qua Gateway |
| 2026-12-19 | Nam | NAM-03 | SCR-11 dùng API client và STOMP chung, nhận bản tạm trực tiếp qua phiên thu NEN-DESK-04. Thay hướng dẫn bindTranscriptAudio ngày 14/12 bằng subscribeAudioSession. Tại trang `/meetings/:meetingId/live`, người đã JOINED có quyền gửi audio bấm bật mic, kiểm điều khoản và trạng thái LIVE trước khi mở. Xử lý tắt mic, tạm dừng, tiếp tục, mất khung, gỡ quyền và tải lại khi nối lại. Đã chạy `npm --prefix desktop-app test` (331 test), `npm --prefix desktop-app run lint` và `npm --prefix desktop-app run build`. Test SCR-11 dùng mic, REST, STOMP và server audio giả lập. Chưa thử từ phòng họp thật. |
| 2026-12-19 | Nam | NAM-04 | SCR-08 và SCR-12 tại `/meetings/:meetingId` hiển thị phiên âm theo thời gian, bookmark và mốc tạm dừng. Lọc nhiều người, cuộn tới bằng chứng, sao chép toàn bộ, nghe WAV qua nguồn MinIO trong CSP. Đã chạy `npm --prefix desktop-app test` (347 test qua), `npm --prefix desktop-app run lint` và `npm --prefix desktop-app run build`. Test giao diện dùng REST giả lập, chưa nghe thử trên Electron với MinIO thật. |
| 2026-12-20 | Nam | NAM-07 | SCR-06 tìm phiên âm theo nhóm, phân trang và mở đúng đoạn trên SCR-12. SCR-12 tô đậm kết quả, chuyển trước và sau, kết hợp lọc người nói. Đã chạy `npm --prefix desktop-app test` (349 test qua), `npm --prefix desktop-app run lint` và `npm --prefix desktop-app run build`. Test giao diện dùng REST giả lập. |
| 2026-12-20 | Nam | NAM-08 | SCR-08 lấy tiến độ qua GET /meetings/{id}/minutes, cập nhật phiên âm sau khi xử lý và hiển thị lý do lỗi. Chạy `npm --prefix desktop-app test` (351 test qua với REST giả lập), `npm --prefix desktop-app run lint` và `npm --prefix desktop-app run build`. |
