# Tiến độ desktop-app

| Mục | Nội dung |
|---|---|
| Người phụ trách khung | Trường |
| Nhánh | `dev/truong` |
| Tài liệu | [desktop.md](../docs/architecture/desktop.md), [focus-engine.md](../docs/architecture/focus-engine.md), mục 17 [COMMON-ARCHITECTURE.md](../COMMON-ARCHITECTURE.md) |

Thư mục `desktop-app` mới có file này. Khi tạo khung bằng electron-vite, giữ file này ở gốc thư mục.

File này ghi phần code đã làm của khung desktop. Mỗi người tự làm màn hình cho use case của mình và ghi tiến độ màn hình ở file TIEN-DO.md của service mình. Link PR, kết quả review và ngày merge vẫn ghi ở file chia việc trên Google Sheet. Cách cập nhật file này ở mục "Cập nhật file tiến độ" của [WORKFLOW.md](../WORKFLOW.md).

Trạng thái dùng chung: `Chưa bắt đầu`, `Đang làm`, `Cần sửa`, `Chờ review`, `Đã merge`, `Tạm hoãn`.

## Việc nền

Việc nền không có dòng riêng trên file chia việc. Người phụ trách theo dõi ở đây.

| Mã | Giai đoạn | Việc | Ưu tiên | Trạng thái |
|---|---|---|---|---|
| NEN-DESK-01 | 1 | Khung desktop-app | M | Chưa bắt đầu |
| NEN-DESK-02 | 1 | Phiên đăng nhập và API client | M | Chưa bắt đầu |
| NEN-DESK-03 | 2 | Realtime, thông báo, deep link | M | Chưa bắt đầu |
| NEN-DESK-04 | 2 | Thu âm và gửi audio | M | Chưa bắt đầu |
| NEN-DESK-05 | 5 | Đóng gói bộ cài Windows | M | Chưa bắt đầu |

### NEN-DESK-01 Khung desktop-app

Cả nhóm gắn màn hình vào khung này, nên đây là việc chặn nhiều người nhất ở giai đoạn 1.

- [ ] Tạo dự án electron-vite với React, React Router, TanStack Query; cấu trúc thư mục theo mục "Cấu trúc thư mục" của desktop.md
- [ ] `webPreferences` (`contextIsolation`, `sandbox`, không `nodeIntegration`), CSP, chặn điều hướng, quyền thiết bị, fuses theo mục "Cấu hình bảo mật Electron"
- [ ] Layout chung, router, kho state
- [ ] Biến `MEETMATE_PROFILE` để chạy hai tài khoản trên một máy
- [ ] Script `npm run lint`, `npm run build`, `npm test` (Vitest)
- [ ] Hướng dẫn cách thêm một màn hình mới vào khung, để Minh, Duy, Nam tự gắn màn hình

Xong khi `npm --prefix desktop-app run lint` và `run build` qua, app mở được cửa sổ SCR-01 (mốc M1).

### NEN-DESK-02 Phiên đăng nhập và API client

Làm cùng Minh (UC-AUTH-02, UC-AUTH-03 ở auth-service).

- [ ] `src/shared/ipc.ts` với các kênh `auth:*`, kiểm tham số bằng Zod; preload công bố `window.meetmate`
- [ ] `TokenStore` lưu refresh token bằng `safeStorage` (C08)
- [ ] `AuthManager` tự refresh access token có khóa, phát `auth:token-refreshed`, `auth:session-ended`
- [ ] API client chung, xử lý `ErrorResponse` theo `code`, `useAction` chống bấm đúp
- [ ] Vitest cho schema IPC, khóa refresh, adapter

Xong khi đăng nhập trên desktop qua Gateway được và access token hết hạn giữa chừng thì tự làm mới, người dùng không thấy lỗi (mốc M2).

### NEN-DESK-03 Realtime, thông báo, deep link

Cần hub STOMP của Minh (UC-NOTI-01).

- [ ] Client STOMP `/ws/realtime` dùng chung, nối lại theo backoff 1, 2, 4, 8, 16, tối đa 30 giây
- [ ] Nối lại được thì gọi REST lấy lại trạng thái cuộc họp, phiên âm, số chưa đọc
- [ ] Thông báo hệ điều hành, khay hệ thống
- [ ] Deep link `meetmate://`, bỏ qua id không phải UUID

### NEN-DESK-04 Thu âm và gửi audio

Cần `/ws/audio` của Nam (UC-TRANS-01). Giao thức theo mục "Thu âm" của desktop.md và OpenAPI ai-service.

- [ ] Thu mic qua `getUserMedia`, hạ về 16 kHz mono PCM 16 bit bằng AudioWorklet
- [ ] Gửi khung 200 ms qua `/ws/audio`, header 12 byte, giữ khung chưa ack tối đa 60 giây (V09)
- [ ] Nối lại bằng `resumeFromSeq`, xử lý mã đóng 4401 đến 4503
- [ ] Chế độ `HOST_LOOPBACK` lấy thêm âm thanh hệ thống
- [ ] Kiểm mic ở phòng chờ (SCR-10)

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
| TRUONG-07 | UC-FOCUS-03 | Nhắc riêng người đang làm việc riêng | 4 | Chưa bắt đầu | NEN-DESK-01 |

Màn hình của use case khác do người phụ trách use case đó làm, đều cần NEN-DESK-01 và NEN-DESK-02.

## Nhật ký

Thêm dòng mới ở cuối bảng sau mỗi lần code.

| Ngày | Người | Mã | Đã làm |
|---|---|---|---|
| 2026-12-13 | Trường | | Tạo file tiến độ. Chưa có code desktop |
