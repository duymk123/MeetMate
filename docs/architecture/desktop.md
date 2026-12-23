# Desktop app

Desktop app là client duy nhất của MeetMate, viết bằng Electron cho Windows (C09). Tài liệu này mô tả các process, kênh IPC, cấu hình bảo mật, phiên đăng nhập, thu âm, realtime, liên kết `meetmate://`, đóng gói và cập nhật. Focus engine có tài liệu riêng ở [focus-engine.md](focus-engine.md).

| Phiên bản | Ngày | Trạng thái |
|---|---|---|
| 0.1 | 2026-12-13 | Bản nháp, theo C02, C08, C09, C10, V09 và OpenAPI 0.1 |

Nguồn: mục 5 và 8 [SYSTEM-OVERVIEW](../../SYSTEM-OVERVIEW.md), mục 17 [COMMON-ARCHITECTURE](../../COMMON-ARCHITECTURE.md), [decision log](../project-clarifications.md), [docs/api](../api/README.md), [use case](../use-cases/README.md).

## Nguyên tắc

| Mã | Nguyên tắc | Nguồn |
|---|---|---|
| DA-1 | Renderer không có quyền Node.js, không đọc file, không giữ refresh token. Mọi việc cần hệ điều hành đi qua hàm preload công bố | NFR-06, C08 |
| DA-2 | Main process kiểm mọi tham số IPC như kiểm request từ ngoài vào | NFR-06 |
| DA-3 | Một api client duy nhất trong renderer. Component không gọi `fetch` | Mục 17 COMMON-ARCHITECTURE |
| DA-4 | Server quyết định trạng thái. Message realtime chỉ là gợi ý làm mới; mất message thì gọi REST | OpenAPI notification-service |
| DA-5 | Code phụ thuộc hệ điều hành (đọc cửa sổ, loopback, lưu token, đăng ký `meetmate://`) nằm trong module riêng theo nền tảng | C09 |
| DA-6 | Không có URL backend viết cứng. Địa chỉ Gateway lấy từ cấu hình lúc build | Mục 17.5 COMMON-ARCHITECTURE |

## Process

```mermaid
flowchart LR
    subgraph Main[Main process: Node.js]
        WIN[Cửa sổ, tray, menu]
        AUTH[TokenStore + AuthManager]
        MON[monitor: cửa sổ, idle, phân loại]
        FS[Hộp thoại file, đọc file nhập]
        DL[Deep link meetmate://]
        UPD[Updater]
    end
    subgraph Preload
        BR[contextBridge: window.meetmate]
    end
    subgraph Renderer[Renderer: React + Vite]
        UI[Màn hình SCR-01 đến SCR-21]
        API[lib/api]
        RT[lib/realtime: STOMP, audio socket]
        AUD[AudioWorklet]
        ENG[lib/focus]
        CALL[lib/call: cuộc gọi video]
    end
    subgraph Workers
        VIS[focus-vision.worker]
    end
    Main <-->|IPC| BR
    BR <--> Renderer
    ENG --> VIS
    API -->|HTTPS| GW[(Gateway :8080)]
    RT -->|WebSocket| GW
    CALL -->|WebRTC| LK[(LiveKit Cloud)]
```

| Process | Chạy gì | Không được làm |
|---|---|---|
| Main | Tạo cửa sổ, tray, thông báo Windows. Giữ refresh token. Đọc cửa sổ foreground và idle. Mở hộp thoại lưu và chọn file. Nhận `meetmate://`. Kiểm cập nhật | Gọi REST nghiệp vụ thay renderer. Chỉ gọi nhóm `/auth/desktop/*` và `POST /auth/register` (response có refresh token) |
| Preload | Công bố `window.meetmate` qua `contextBridge` | Lộ `ipcRenderer` hay module Node.js |
| Renderer | Giao diện, api client, STOMP, gửi audio, focus engine | Đọc file, giữ refresh token, đọc tên cửa sổ |
| Web Worker | MediaPipe Face Landmarker | Gửi khung hình ra ngoài worker |

Renderer gọi REST và mở WebSocket trực tiếp tới Gateway. Main không làm proxy vì sẽ thêm một tầng chuyển dữ liệu audio và realtime không cần thiết.

## Cấu hình bảo mật Electron

| Mục | Giá trị |
|---|---|
| `webPreferences` | `contextIsolation: true`, `nodeIntegration: false`, `sandbox: true`, `webSecurity: true`, `webviewTag: false` |
| Nguồn giao diện | Bản build: `file://` từ thư mục app trong gói. Dev: dev server Vite `http://localhost:5173`. Trang `file://` gửi `Origin: file://` khi mở WebSocket, không gửi `Origin` khi gọi REST (đo với Electron 45.7.0); tắt fuse `GrantFileProtocolExtraPrivileges` thì phải đo lại |
| Điều hướng | `will-navigate` chặn mọi địa chỉ khác nguồn giao diện. `setWindowOpenHandler` trả `deny`; link `https:` mở bằng `shell.openExternal` sau khi kiểm scheme |
| Quyền thiết bị | `session.setPermissionRequestHandler` chỉ cho `media` (mic, camera), `clipboard-sanitized-write` (ghi clipboard, ví dụ chép mã mời nhóm) và `display-capture` trong lượt cho phép thu âm hệ thống hoặc chia sẻ màn hình (dòng dưới), từ nguồn giao diện; từ chối mọi quyền khác, kể cả đọc clipboard |
| `desktopCapturer` | Chỉ main gọi, trong `setDisplayMediaRequestHandler` (chỉ đăng ký trên Windows, `src/main/platform/win32/display-media.ts`). Hai loại lượt, mỗi lượt 10 giây cho đúng một lần `getDisplayMedia`: `capture:loopback-allow` cho âm thanh hệ thống, renderer chỉ gọi khi cuộc họp là `HOST_LOOPBACK` và máy này gửi audio; `capture:screen-allow` cho hình của đúng màn hình người dùng chọn, không kèm âm thanh, renderer chỉ gọi khi người dùng bấm chia sẻ trong cuộc gọi (C18). Yêu cầu có xin audio dùng lượt thứ nhất, không xin audio dùng lượt thứ hai. Ngoài lượt hoặc khác nguồn giao diện thì main trả `null` (từ chối). Không liệt kê cửa sổ (`types: ['screen']`) |
| Content Security Policy | Xem dưới |
| Yêu cầu mạng | `session.webRequest.onBeforeRequest` chỉ cho origin của `<API_BASE_URL>`, `<WS_BASE_URL>`, `<MINIO_PUBLIC_URL>`, LiveKit (`https`, `wss` tới `*.livekit.cloud`, cổng 443) và file trong thư mục giao diện (bản dev: dev server); chặn mọi yêu cầu khác (`isAllowedRequest`, `src/main/security.ts`). CSP trong thẻ meta không áp dụng cho Web Worker chạy từ `file://`, nên đây là lớp chặn duy nhất của worker giữ hình camera. `net.fetch` của main dùng chung session nên cũng qua bộ lọc. Tiếng, hình WebRTC không đi qua `webRequest`; địa chỉ của chúng do LiveKit trả về sau khi nối |
| IPC | Kiểm `event.senderFrame.url` là nguồn giao diện. Tham số kiểm bằng Zod trong `src/main/ipc/` |
| Fuses | Tắt `RunAsNode`, `EnableNodeCliInspectArguments`, `EnableNodeOptionsEnvironmentVariable`. Bật `EnableEmbeddedAsarIntegrityValidation`, `OnlyLoadAppFromAsar` |
| DevTools | Chỉ mở ở bản dev |

```text
default-src 'self';
script-src 'self' 'wasm-unsafe-eval';
worker-src 'self' blob:;
connect-src 'self' <API_BASE_URL> <WS_BASE_URL> https://*.livekit.cloud wss://*.livekit.cloud;
img-src 'self' data: blob: <MINIO_PUBLIC_URL>;
media-src 'self' blob: <MINIO_PUBLIC_URL>;
style-src 'self' 'unsafe-inline';
object-src 'none'; base-uri 'none'; frame-ancestors 'none'
```

`wasm-unsafe-eval` cần cho MediaPipe chạy WebAssembly. `style-src 'unsafe-inline'` cần cho style inline của Radix UI, shadcn/ui. `<API_BASE_URL>`, `<WS_BASE_URL>`, `<MINIO_PUBLIC_URL>` được thay lúc build từ biến môi trường. `<MINIO_PUBLIC_URL>` là địa chỉ MinIO máy desktop với tới. Renderer dùng URL ký sẵn cho ảnh đại diện (UC-AUTH-05) và nghe từng đoạn WAV qua `<audio>` (UC-TRANS-02). Không lưu URL vào lịch sử điều hướng.

SCR-12 nhận liên kết bằng chứng nội bộ `/meetings/{meetingId}?segmentId={segmentId}`. Khi cuộc họp đã kết thúc, màn hình mở phần phiên âm và cuộn tới đoạn được dẫn.

## IPC

Mọi kênh có dạng `<miền>:<việc>`. Kiểu tham số và kết quả khai báo ở `src/shared/ipc.ts`, dùng chung cho main, preload, renderer.

| Kênh | Kiểu | Chiều | Tham số, kết quả | Dùng ở |
|---|---|---|---|---|
| `auth:login` | invoke | R → M | `{ email, password, remember }` → `{ accessToken, expiresIn, persisted }` | SCR-01 |
| `auth:register` | invoke | R → M | `{ verificationToken, fullName, displayName?, password }` → `{ accessToken, expiresIn, persisted }` | SCR-02 |
| `auth:access-token` | invoke | R → M | Không tham số → `{ accessToken, expiresIn }` hoặc `null` | Khởi động, sau 401 |
| `auth:logout` | invoke | R → M | Không tham số | Menu tài khoản, tray |
| `auth:token-refreshed` | event | M → R | `{ accessToken, expiresIn }` | api client, `lib/realtime` |
| `auth:session-ended` | event | M → R | `{ reason: 'REFRESH_FAILED' \| 'ACCOUNT_DISABLED' \| 'LOGGED_OUT' }` | Về SCR-01 |
| `focus:start` | invoke | R → M | `{ sessionId, catalogVersion, appExceptions }` → `{ started: boolean }` | Mở phiên giám sát, tiếp tục sau tạm dừng |
| `focus:stop` | invoke | R → M | Không tham số | Tạm dừng, rời phòng, đăng xuất |
| `focus:foreground` | event | M → R | `ForegroundSample` (focus-engine.md) | Focus engine |
| `focus:idle` | event | M → R | `{ at, idleSeconds, locked }` | Focus engine |
| `catalog:update` | invoke | R → M | Danh mục từ `GET /focus/app-catalog` | Khi `catalogVersion` đổi |
| `capture:loopback-allow` | invoke | R → M | `{ meetingId }`. Mở lượt 10 giây cho một lần `getDisplayMedia` | Ngay trước `getDisplayMedia` ở `HOST_LOOPBACK` |
| `capture:screens` | invoke | R → M | Không tham số → `[{ screenId, width, height, primary }]` | Chọn màn hình để chia sẻ. Không có ảnh, không có tên cửa sổ |
| `capture:screen-allow` | invoke | R → M | `{ meetingId, screenId }`. Mở lượt 10 giây cho một lần `getDisplayMedia` lấy đúng màn hình đó | Ngay trước khi chia sẻ màn hình (UC-MEET-05 A7) |
| `file:save` | invoke | R → M | `{ suggestedName, mimeType, bytes }` → `{ saved: boolean }` | Xuất biên bản (UC-SUM-06) |
| `file:pick-recording` | invoke | R → M | Không tham số → `{ fileId, name, sizeBytes }` hoặc `null` | SCR-20 |
| `file:read-part` | invoke | R → M | `{ fileId, offset, length }` → `ArrayBuffer` | Tải từng phần file nhập |
| `notify:show` | invoke | R → M | `{ notificationId?, title, body, deepLink?, silent? }` | Thông báo Windows (UC-NOTI-01 bước 4), lời nhắc tập trung (UC-FOCUS-03) |
| `tray:unread` | invoke | R → M | `{ count }` | Số chưa đọc ở tray và nút taskbar |
| `link:open` | event | M → R | `{ path, notificationId? }`, `path` đã kiểm | Deep link, bấm thông báo Windows, menu tray |
| `app:quit-guard` | invoke | R → M | `{ inMeeting: boolean }` | Hỏi lại khi đóng app giữa họp |

Kênh invoke trả `{ ok: true, value }` hoặc `{ ok: false, error: { code, status, ... } }` (kiểu `IpcResult` trong `src/shared/ipc.ts`), vì Electron làm mất các trường riêng của Error khi ném qua IPC. `code` theo OpenAPI, `NETWORK_ERROR` khi main không gọi được server. Bảng trên ghi phần `value`.

`auth:login` nhận `remember` là ô "Giữ đăng nhập trên máy này" (UC-AUTH-02 A2). `persisted` sai khi không giữ đăng nhập hoặc máy không mã hóa được (E4). Kết quả không có hồ sơ người dùng: response đăng nhập của auth-service không có, và main không gọi REST nghiệp vụ. Renderer gọi `GET /me` sau khi có token (UC-AUTH-02 bước 6).

`auth:register` gửi `RegisterRequest` của OpenAPI auth-service tới `POST /auth/register` (UC-AUTH-01 bước 7, 8). Main giữ phiên như `auth:login` với `remember` đúng, vì SCR-02 không có ô "Giữ đăng nhập trên máy này". `persisted` sai khi máy không mã hóa được.

`file:pick-recording` trả `fileId` thay vì đường dẫn. Main giữ bảng `fileId` sang đường dẫn, nên renderer không đọc được file nào ngoài file người dùng vừa chọn. Bảng bị xóa khi tải xong hoặc app đóng.

`file:pick-recording` chỉ cho đuôi mp3, wav, m4a, webm và từ chối file trên 500 MB (V08). Kiểm này để báo lỗi sớm; ai-service vẫn kiểm lại.

`focus:start` trả `started` sai khi main chưa có danh mục ứng dụng đúng `catalogVersion`. Renderer tải danh mục, gọi `catalog:update` rồi gọi lại. Main chỉ đọc cửa sổ và thời gian không thao tác giữa `focus:start` và `focus:stop`; trang tải lại, trang hỏng hoặc đăng xuất thì main tự ngừng.

`notify:show` chỉ hiện thông báo, renderer quyết định có gọi hay không (mục "Cửa sổ, tray, thông báo"). Main kiểm `deepLink` theo bảng ở mục "Liên kết meetmate://", link sai thì bấm vào mở SCR-18. Bấm thông báo thì main gửi `link:open` kèm `notificationId` để renderer đánh dấu đã đọc (UC-NOTI-01 bước 5). Link từ Windows và mục "Thông báo" của tray không có `notificationId`.

Lời nhắc tập trung gọi `notify:show` không kèm `deepLink`: bấm vào chỉ đưa cửa sổ lên trước, người dùng vẫn ở phòng họp. `silent` đúng thì Windows không phát tiếng chuông (UC-FOCUS-03 A2).

## Phiên đăng nhập

Theo C08, main giữ refresh token, renderer chỉ có access token trong bộ nhớ.

```mermaid
sequenceDiagram
    participant R as Renderer
    participant M as Main
    participant A as auth-service
    R->>M: auth:login {email, password, remember}
    M->>A: POST /auth/desktop/login
    A-->>M: accessToken, refreshToken, expiresIn
    M->>M: safeStorage.encryptStringAsync(refreshToken), ghi file
    M-->>R: accessToken, expiresIn, persisted
    R->>A: GET /me (Bearer accessToken)
    A-->>R: hồ sơ, vai trò
    Note over M: Còn 60 giây trước khi access token hết hạn
    M->>A: POST /auth/desktop/refresh
    A-->>M: cặp token mới (refresh token cũ hết hiệu lực)
    M-->>R: event auth:token-refreshed
```

| Việc | Quy tắc |
|---|---|
| Lưu | `safeStorage.encryptStringAsync` (DPAPI), ghi file `session.bin` trong `app.getPath('userData')`. `safeStorage.isAsyncEncryptionAvailable()` sai, hoặc người dùng bỏ ô "Giữ đăng nhập", thì refresh token chỉ nằm trong bộ nhớ của main, người dùng đăng nhập lại mỗi lần mở app. Bản đồng bộ `encryptString` đã lỗi thời từ Electron 45 |
| Khởi động | Có `session.bin` thì main gọi refresh ngay. Thành công thì renderer nhận access token, gọi `GET /me`. `INVALID_REFRESH_TOKEN` thì xóa file, mở SCR-01 |
| Làm mới | Main tự làm mới trước khi access token hết hạn 60 giây (token sống dưới 2 phút thì ở nửa đời token), phát `auth:token-refreshed`. Renderer thấy token còn dưới 15 giây mà chưa có token mới (máy vừa thức dậy) thì hỏi lại qua `auth:access-token` |
| Làm mới lỗi | `ACCOUNT_DISABLED` (403): xóa `session.bin`, phát `auth:session-ended { ACCOUNT_DISABLED }`. `INVALID_REFRESH_TOKEN` (401) và lỗi 4xx khác: như trên, lý do `REFRESH_FAILED`. Mất mạng, 429, 5xx: giữ phiên, thử lại sau 5, 10, 20 rồi mỗi 30 giây. Mở app lúc mất mạng thì renderer hiện "Không kết nối được máy chủ" kèm nút thử lại, không về SCR-01 |
| Một lần làm mới | Nhiều lời gọi `auth:access-token` cùng lúc dùng chung một yêu cầu refresh. Refresh token xoay vòng (BR-AUTH-06), gọi hai lần song song sẽ làm hỏng phiên |
| Renderer gặp 401 | Gọi `auth:access-token` một lần, gửi lại request một lần. Vẫn 401 thì gọi `auth:logout` để main xóa phiên, rồi về SCR-01. Riêng 401 mang `INVALID_CREDENTIALS` (sai mật khẩu hiện tại khi đổi mật khẩu, UC-AUTH-05 E3) thì báo lỗi ở form, giữ phiên |
| Sau khi có token mới | `lib/realtime` gửi `{"type":"token"}` trên `/ws/audio`, ngắt rồi `CONNECT` lại STOMP (OpenAPI ai-service, notification-service) |
| Đăng xuất | Main xóa `session.bin` và refresh token trong bộ nhớ, phát `auth:session-ended { LOGGED_OUT }`, rồi gọi `POST /auth/desktop/logout` (chờ tối đa 5 giây). Lỗi mạng vẫn xóa (UC-AUTH-03 E1). Renderer xóa cache TanStack Query |
| Log | Không ghi token ra log ở main lẫn renderer (C08) |

Gửi, kiểm OTP (SCR-02, SCR-03) và đặt lại mật khẩu không cần token, renderer gọi thẳng REST. Bước tạo tài khoản của SCR-02 đi qua `auth:register`, vì response có refresh token.

## Gọi REST

api client (`src/renderer/lib/api/client.ts`) theo mục 17.2 COMMON-ARCHITECTURE, khác ở các điểm:

| Điểm | Bản web | Desktop |
|---|---|---|
| Base URL | `NEXT_PUBLIC_API_BASE_URL` | `import.meta.env.VITE_API_BASE_URL` |
| Làm mới token | `POST /auth/refresh` có cookie | `window.meetmate.auth.accessToken()` qua IPC |
| `credentials` | `include` | `omit`, không dùng cookie |
| `X-Client-Version` | Không có | Main gửi trên `/auth/desktop/*`, renderer gửi trên mọi request. CORS của Gateway cho header này (NEN-GW-04) |

Route dùng React Router (C10), tổ chức theo `src/renderer/app/`. Các quy tắc còn lại của mục 17 giữ nguyên: `endpoints.ts` khớp OpenAPI, `adapters.ts`, hook TanStack Query, bảng lỗi theo `code`, `Idempotency-Key` sinh một lần cho mỗi thao tác.

## Realtime

Renderer mở hai kết nối, cả hai qua Gateway.

| Kết nối | Khi nào mở | Đóng khi | Đặc tả |
|---|---|---|---|
| `/ws/realtime` (STOMP) | Sau đăng nhập, suốt phiên | Đăng xuất, đóng app | OpenAPI notification-service |
| `/ws/audio` | Cuộc họp `LIVE` và `JoinResult.sendsAudio` đúng | Rời phòng, `MEETING_ENDED`, cuộc họp `PAUSED` thì giữ kết nối, ngừng gửi khung | OpenAPI ai-service |

| Việc | Quy tắc |
|---|---|
| Đăng ký topic | Sau `POST /meetings/{id}/join`, `SUBSCRIBE` các topic trong `JoinResult.topics`. Chủ trì thêm `/topic/meetings/{id}/focus` |
| Nối lại STOMP | Backoff 1, 2, 4, 8, 16, tối đa 30 giây. Nối được thì gọi lại REST lấy trạng thái cuộc họp, phiên âm từ đoạn cuối đã có, số chưa đọc |
| Token sai | Frame `ERROR` `UNAUTHORIZED`: lần nối lại sau lấy token mới qua `auth:access-token`. Không còn token (phiên đã kết thúc) thì dừng, không nối lại |
| Mất quyền topic | Frame `ERROR` `FORBIDDEN` không ghi subscription nào bị từ chối, nên desktop bỏ mọi subscription `/topic/meetings/**` và báo màn hình đang dùng chúng; `/user/queue/notifications` giữ nguyên. Màn hình gọi REST để biết trạng thái mới. Khi notification-service ghi destination vào frame `ERROR` thì chỉ bỏ subscription đó |
| Payload | Message chỉ là gợi ý làm mới. Renderer kiểm payload bằng Zod, sai thì bỏ qua, không ghi nội dung ra log |
| Heartbeat họp | `POST /meetings/{id}/heartbeat` mỗi `heartbeatIntervalSeconds` khi `JOINED`. Heartbeat chạy trong renderer, cửa sổ thu nhỏ vẫn chạy vì `backgroundThrottling: false` cho cửa sổ chính (phòng họp là một trang trong cửa sổ này) |
| Mã đóng `/ws/audio` | Xử lý theo bảng mã 4401 đến 4503 trong OpenAPI ai-service |

## Thu âm

```mermaid
flowchart LR
    MIC[getUserMedia mic<br/>echoCancellation, noiseSuppression, autoGainControl] --> CTX
    LB[getDisplayMedia audio<br/>chỉ HOST_LOOPBACK] --> CTX
    CTX[AudioContext 16 kHz<br/>Chromium đổi tần số mẫu] --> WL[AudioWorklet<br/>trộn mono, PCM 16 bit, cắt khung]
    WL -->|khung 200 ms| BUF[Bộ đệm theo seq]
    BUF --> WS[/ws/audio/]
    WL -->|mức âm lượng| SPK[Thanh mức mic,<br/>SpeechActivity cho focus engine]
```

| Chế độ (C02) | Máy gửi audio | Nguồn |
|---|---|---|
| `PER_DEVICE` | Mọi người tham gia | Mic của máy |
| `HOST_LOOPBACK` | Chỉ máy chủ trì | Mic cộng âm thanh hệ thống |
| `ROOM` | Chỉ máy chủ trì | Mic của máy (mic phòng) |
| `IMPORT` | Không máy nào gửi trực tiếp | File tải lên ở SCR-20 |

| Việc | Quy tắc |
|---|---|
| Khung | 200 ms (`maxFrameMs` trong frame `ready`), header 12 byte, PCM 16 bit little-endian theo OpenAPI ai-service |
| Tần số mẫu | `AudioContext` tạo ở 16 kHz, Chromium tự đổi tần số mẫu của mic và loopback. Worklet chỉ trộn về một kênh, đổi sang PCM 16 bit và cắt khung. Máy không dựng được context 16 kHz với các nguồn thì dùng tần số mặc định, worklet tự hạ mẫu |
| Định dạng | Frame `ready` khác 16000 Hz, khác 1 kênh hoặc `maxFrameMs` dưới 200 thì desktop đóng kết nối, dừng với `PROTOCOL_MISMATCH`, không gửi khung nào |
| `seq` | Đếm theo cuộc họp trong một lần mở app (cùng `clientSessionId`), bắt đầu từ 0. Vào lại cùng cuộc họp thì đếm tiếp |
| `capturedAtMs` | Tính từ `startedAt` của cuộc họp theo đồng hồ máy cộng độ lệch với server. Độ lệch ước từ header `Date` của `POST /join` (`audio/clock.ts`, lệch dưới 1 giây coi là 0). CORS của Gateway cho renderer đọc `Date` từ NEN-GW-04; không đọc được thì độ lệch là 0 (tin đồng hồ Windows). Khung thu trước `startedAt` bị bỏ |
| Ack | `ack` là cộng dồn: mọi khung có `seq` không lớn hơn `seq` của ack đã được lưu, desktop xóa khỏi bộ đệm |
| Bộ đệm | Giữ khung chưa được ack, tối đa 60 giây (V09). Đầy thì bỏ khung cũ nhất và hiện "Mất một phần âm thanh" (UC-TRANS-01 A1) |
| Nối lại | Mở lại `/ws/audio` với `resumeFromSeq` là `lastAckSeq + 1`, gửi lại khung trong bộ đệm có `seq` lớn hơn `lastAckSeq` của frame `ready`. Vào lại cùng cuộc họp thì `resumeFromSeq` là `seq` kế tiếp: khung chưa ack của lần trước đã bỏ khi rời phòng. Chờ giữa các lần như STOMP; mở được socket mà 10 giây không có `ready` thì mở lại |
| Mã đóng | 4401: lần mở sau hỏi main token mới. 4403, 4409, 4410, 4429: dừng hẳn, báo phòng họp (`stopped` kèm lý do; 4409 kèm `reason` của server để tải lại trạng thái). 4503 và mất mạng: giữ bộ đệm, nối lại. Không còn phiên đăng nhập thì dừng |
| Token mới | Main làm mới token thì gửi frame `token` trên kết nối đang mở, không mở lại |
| Tạm dừng họp | Ngừng gửi khung, xóa khung chụp sau mốc tạm dừng. Mic vẫn mở để người dùng không phải cấp quyền lại |
| Tắt tiếng | Nút tắt mic trong SCR-11 ngừng gửi khung, không đóng kết nối |
| Loopback | Renderer gọi `capture:loopback-allow` rồi `getDisplayMedia`. Main trả nguồn `screen` đầu tiên với `audio: 'loopback'` trong `setDisplayMediaRequestHandler`. Renderer bỏ track video ngay sau khi nhận. Mic và âm thanh hệ thống cộng vào một kênh, vì giao thức chỉ có `channels: 1` |
| Cửa sổ ẩn | `backgroundThrottling: false` cho cửa sổ chính: thu nhỏ hay ẩn xuống tray vẫn gửi đủ khung, nối lại đúng hẹn |
| Lỗi mic | `CaptureError` mang `MIC_PERMISSION_DENIED`, `MIC_NOT_FOUND`, `MIC_UNAVAILABLE`, `LOOPBACK_UNAVAILABLE`, `AUDIO_UNAVAILABLE`. Người dùng vẫn ở trong phòng, không gửi audio (UC-MEET-05 E5). Mic đã chọn không còn thì báo `MIC_NOT_FOUND`; phòng họp mở lại không kèm `deviceId` để dùng mic mặc định |
| Tiếng vọng ở `HOST_LOOPBACK` | Loopback có cả tiếng của chính chủ trì phát lại từ ứng dụng họp. Chủ trì nên tắt nghe lại giọng mình trong ứng dụng họp; ai-service xử lý tiếp bằng tách người nói |
| Kiểm thiết bị | SCR-10 hiện mức âm lượng mic và ô xem trước camera trước khi vào phòng (UC-MEET-04) |

## Gọi video

Cuộc họp `callMode = IN_APP` gọi qua LiveKit Cloud (C18, UC-MEET-05 A7). Code ở `lib/call/`, sống ở mức app như `lib/meeting/room.ts`: mở màn hình khác thì cuộc gọi và phiên âm vẫn chạy.

| Việc | Quy tắc |
|---|---|
| Thư viện | `livekit-client`, chỉ nạp khi vào cuộc họp `IN_APP`. `lib/call/livekit.ts` là chỗ duy nhất import |
| Vào, ra | `openRoom` của phòng `IN_APP` xin vé `POST /meetings/{id}/call-token` rồi nối. `closeRoom` ngắt, tắt mic, camera, dừng chia sẻ |
| Mic | Cuộc gọi và phiên âm mở mic riêng, cùng thiết bị đã chọn ở SCR-10, cùng khử vọng. Một nút tắt cả hai. Cuộc gọi chạy từ lúc vào phòng, phiên âm chỉ khi `LIVE` |
| Camera | Tắt khi vào phòng. Bấm tắt thì camera của cuộc gọi đóng hẳn. Camera giám sát (`lib/focus/camera.ts`) là luồng khác, mở cùng cỡ hình (Chromium giữ cỡ của lần mở đầu tiên), không đổi theo nút này |
| Hình | Gửi tối đa 540p kèm hai cỡ nhỏ hơn; máy nhận tự lấy cỡ vừa ô hình và ngừng nhận khi ô không hiện, để tiết kiệm băng thông |
| Chia sẻ màn hình | Một máy một màn hình, 1080p, 15 hình một giây, không có âm thanh hệ thống. Nhiều màn hình thì chọn theo số thứ tự và kích thước. Đang chia sẻ thì S1 không chạy (focus-engine.md) |
| Nối lại | LiveKit tự nối lại khi mạng chập chờn. Bỏ cuộc thì desktop xin vé mới, chờ 2, 4, 8, 16, tối đa 30 giây. `INVALID_STATE`, `CONSENT_REQUIRED`, `CALL_SERVICE_UNAVAILABLE`: dừng, hiện lý do và nút "Thử lại" |
| Bị ngắt hẳn | Phòng gọi bị đóng hoặc bị đưa ra: gửi heartbeat ngay để biết đã hết quyền ở trong phòng chưa, không tự nối lại. Heartbeat trả 404 hoặc 409 thì đóng phòng, SCR-11 tải lại cuộc họp và hiện nút "Vào phòng" thay cho khung cuộc gọi. Vào gọi bằng cùng tài khoản ở máy khác: máy cũ dừng và báo |
| Người trong cuộc gọi | LiveKit chỉ biết `userId`. Tên, ảnh lấy từ `invitees` của cuộc họp |
| Log | Không ghi vé, `userId`, địa chỉ mạng. Log của `livekit-client` tắt (P13) |

## Nhập file ghi âm

SCR-20 tải file theo phần (UC-MEET-10):

1. Renderer gọi `file:pick-recording`, nhận `fileId` và dung lượng.
2. Renderer mở phiên tải `POST /recordings/uploads`, nhận `partSizeBytes` và `totalParts`.
3. Với từng phần, renderer gọi `file:read-part` rồi `PUT .../parts/{partNumber}`. Tối đa 3 phần chạy song song.
4. Gián đoạn thì gọi `GET /recordings/uploads/{uploadId}`, chỉ gửi các phần chưa có trong `receivedParts`.
5. Đủ phần thì gọi `.../complete`.

Phiên tải còn hạn 24 giờ. Renderer lưu `uploadId` và tên file trong `localStorage` để tiếp tục sau khi mở lại app; người dùng phải chọn lại file vì `fileId` không còn.

## Liên kết meetmate://

Email và thông báo có link dạng `meetmate://meetings/{meetingId}/minutes` (UC-NOTI-02).

| Việc | Quy tắc |
|---|---|
| Đăng ký | Bộ cài NSIS ghi `meetmate://` vào registry theo `protocols` trong `electron-builder.yml`. Bản cài gọi lại `app.setAsDefaultProtocolClient('meetmate')` lúc chạy. Bản dev không ghi registry: thử deep link bằng cách chạy instance thứ hai với link làm tham số, ví dụ `npx electron . meetmate://teams` |
| Một instance | `app.requestSingleInstanceLock()`. Instance thứ hai chuyển URL cho instance đang chạy qua `second-instance`, rồi thoát |
| Kiểm | Main parse URL bằng `src/shared/deep-link.ts`, chỉ nhận các đường dẫn trong danh sách cho phép, mỗi id phải là UUID (đổi về chữ thường). Tên đường dẫn phân biệt hoa thường, bỏ một `/` ở cuối, tối đa 512 ký tự. Không khớp thì bỏ qua, log không ghi link |
| Đường dẫn cho phép | Các đường dẫn trong bảng dưới. Mỗi `{id}` là UUID |
| Chưa đăng nhập | Giữ đường dẫn, mở sau khi đăng nhập |
| Trang chưa tải xong | Main giữ link mới nhất, gửi `link:open` khi trang tải xong (`did-finish-load`). Đổi hash không làm trang mất sẵn sàng, chỉ tải trang mới (`did-navigate`) mới làm |

notification-service ghi `notifications.link` theo bảng này. Thêm loại thông báo mới thì thêm dòng vào đây trước.

| Đường dẫn | Màn hình | Loại thông báo |
|---|---|---|
| `teams` | SCR-05 | `TEAM_INVITED`, `TEAM_MEMBER_REMOVED` |
| `teams/{teamId}` | SCR-06 | `TEAM_MEMBER_JOINED` |
| `meetings/{meetingId}` | SCR-08 chi tiết, SCR-10 khi cuộc họp `LIVE`, SCR-12 khi đã kết thúc | `MEETING_SCHEDULED`, `MEETING_UPDATED`, `MEETING_CANCELLED`, `MEETING_REMINDER`, `MEETING_STARTED`, `PROCESSING_FAILED` |
| `meetings/{meetingId}/minutes` | SCR-13 | `MINUTES_DRAFT_READY`, `MINUTES_PUBLISHED` |
| `meetings/{meetingId}/task-suggestions` | SCR-14 | `TASKS_SUGGESTED` |
| `meetings/{meetingId}/focus-report` | SCR-16 | `FOCUS_REPORT_READY` cho chủ trì, `FOCUS_DISPUTE_SUBMITTED` |
| `tasks/{taskId}` | SCR-15 chi tiết | `TASK_ASSIGNED`, `TASK_DONE`, `TASK_DUE_SOON`, `TASK_OVERDUE` |
| `focus/me` | SCR-17 | `FOCUS_REPORT_READY` cho người có cảnh báo (BR-FOCUS-04, UC-FOCUS-06), `FOCUS_DISPUTE_RESOLVED` |
| `notifications` | SCR-18 | Mở từ tray |

Renderer vẫn gọi REST kiểm quyền khi mở màn hình. Link chỉ là điều hướng.

## Cửa sổ, tray, thông báo

| Mục | Quy tắc |
|---|---|
| Đóng cửa sổ chính | Ẩn xuống tray, app tiếp tục nhận thông báo. Thoát hẳn qua menu tray "Thoát" |
| Đóng khi đang họp | Hỏi lại qua `app:quit-guard`. Thoát thì gọi rời phòng và đóng phiên giám sát trước, tối đa 3 giây |
| Tray | Bấm trái mở cửa sổ. Bấm phải mở menu "Mở MeetMate", "Thông báo (N)" (SCR-18), "Đăng xuất", "Thoát". Chưa đăng nhập thì không có "Đăng xuất" và "Thông báo" bị mờ. Icon tạm vẽ bằng code (`src/main/tray-icon.ts`), thay khi có icon thiết kế |
| Thông báo Windows | Renderer gọi `notify:show` khi cửa sổ thu nhỏ hoặc không được chọn (UC-NOTI-01 bước 4), `osNotification` của loại đó bật trong `notification_preferences` (chưa tải được thì vẫn hiện), và khi đang họp chỉ cho thông báo của cuộc họp đó (A3). Bấm vào thông báo mở deep link của nó và đánh dấu đã đọc. Lời nhắc tập trung (UC-FOCUS-03) không theo các điều kiện này: luôn hiện, kèm thông báo trong SCR-11. AppUserModelID là `appId` ở bản cài, đường dẫn `electron.exe` ở bản dev |
| Số chưa đọc | Tray Windows không có badge số: icon tray thêm chấm đỏ, tooltip ghi số (trên 99 ghi "99+"), nút taskbar có overlay chấm đỏ. Windows chỉ hiện overlay khi bật "Show badges on taskbar apps". Số lấy từ `GET /notifications/unread-count`, cộng theo `/user/queue/notifications`, tải lại khi nối lại STOMP |
| Khởi động cùng Windows | Tắt mặc định, người dùng bật ở SCR-04 |
| Ngủ máy | `powerMonitor` `suspend`: ngừng gửi audio, đánh dấu nối lại khi `resume` |

## Lưu trên máy

| Dữ liệu | Nơi lưu | Xóa khi |
|---|---|---|
| Refresh token | `userData/session.bin`, mã hóa DPAPI | Đăng xuất, refresh thất bại |
| Danh mục ứng dụng và `catalogVersion` | `userData/app-catalog.json` | Có bản mới |
| Outbox cảnh báo tập trung, chỉ có trường gửi lên server | `localStorage`, khóa `meetmate.focus.outbox` | Gửi xong, hoặc 5 phút sau khi phiên giám sát đóng, hoặc người khác đăng nhập trên máy này |
| Phiên tải file dang dở | `localStorage` của renderer | Tải xong hoặc hết 24 giờ |
| Cài đặt giao diện (theme, ngôn ngữ) | `localStorage` | Người dùng đổi |
| Mic đã chọn ở SCR-10 (`deviceId` Chromium cấp cho app, không phải tên thiết bị) | `localStorage`, khóa `meetmate.audio.inputDeviceId` | Người dùng chọn mic khác hoặc mic mặc định |
| Tắt tiếng chuông của lời nhắc tập trung (SCR-04) | `localStorage`, khóa `meetmate.focus.nudgeSound` | Người dùng bật lại |
| Log | `userData/logs/`, xoay vòng theo ngày, giữ 7 file | Tự xóa file cũ |

Không lưu audio, phiên âm, biên bản ra đĩa ngoài file người dùng chủ động xuất. Cache TanStack Query chỉ ở bộ nhớ.

## Cấu trúc thư mục

Giữ như mục 5.5 SYSTEM-OVERVIEW, chi tiết thêm:

```text
src/
├── main/
│   ├── index.ts                 # cửa sổ, webPreferences, CSP, single instance
│   ├── ipc/                     # một file mỗi miền: auth.ts, focus.ts, file.ts, notify.ts, capture.ts
│   ├── capture/                 # loopback-gate, screen-gate: lượt cho phép getDisplayMedia 10 giây
│   ├── auth/auth-client.ts      # gọi /auth/desktop/* qua Gateway
│   ├── auth/token-store.ts      # safeStorage + session.bin
│   ├── auth/auth-manager.ts     # login, refresh có khóa, logout
│   ├── monitor/                 # focus-monitor (đọc cửa sổ, idle mỗi 2 giây), app-classifier, catalog-store
│   ├── platform/win32/          # foreground-window.ts (Win32 API qua koffi), display-media.ts (C09)
│   ├── deep-link.ts             # lấy link meetmate:// từ argv
│   ├── link-relay.ts            # giữ link:open tới khi trang tải xong
│   ├── tray.ts, tray-icon.ts, notifications.ts, updater.ts
├── preload/index.ts             # window.meetmate
├── shared/ipc.ts                # tên kênh, kiểu (preload chỉ gói file này)
├── shared/ipc-schemas.ts        # schema Zod của tham số, main kiểm
├── shared/deep-link.ts          # bảng đường dẫn meetmate://, main và renderer dùng chung
└── renderer/                    # như mục 5.5, thêm:
    ├── audio/                   # thu âm: capture, pcm-worklet, session, devices, clock
    ├── workers/                 # focus-vision.worker.ts: tìm khuôn mặt trên hình camera
    ├── lib/call/                # cuộc gọi video qua LiveKit
    └── lib/realtime/            # STOMP; audio-stream, audio-frame, audio-buffer cho /ws/audio
```

## Đóng gói và cập nhật

| Mục | Giá trị |
|---|---|
| Công cụ | electron-vite build, electron-builder đóng gói |
| Bộ cài | NSIS cho Windows x64, cài theo người dùng (không cần quyền admin). `npm run dist` tạo `release/MeetMate-Setup-<phiên bản>.exe`. Địa chỉ Gateway lấy từ `VITE_API_BASE_URL` lúc build, mặc định `http://localhost:8080` |
| `appId` | `vn.meetmate.desktop` |
| Ký số | Chưa có chứng chỉ ở giai đoạn đầu. Windows SmartScreen sẽ cảnh báo khi cài; tài liệu cài đặt ghi cách bỏ qua |
| Model MediaPipe | File ở `desktop-app/resources/`, Vite chép vào `out/renderer/assets` cùng file WASM, không tải lúc chạy. Bản cài nặng thêm khoảng 15 MB |
| Module native đọc cửa sổ | `koffi`, có sẵn bản dựng Node-API cho Windows x64 nên không build lại theo phiên bản Electron, máy dev không cần Visual Studio. `electron-builder` tự để `koffi.node` ở `app.asar.unpacked` |
| Cập nhật | `electron-updater` với provider GitHub Releases của repo. Kiểm lúc khởi động và mỗi 6 giờ. Tải nền, hỏi người dùng cài khi không ở trong cuộc họp (`src/main/updater.ts`). Phát hành: tạo Release có tag `v<phiên bản>` và tải lên file `.exe`, `.exe.blockmap`, `latest.yml` trong `release/` |
| Phiên bản | SemVer, lấy từ `package.json`. Ghi vào header `X-Client-Version` để server log được. Cả main và renderer đều gửi (mục "Gọi REST") |

Bản cập nhật chưa ký vẫn tải được nhưng `electron-updater` không kiểm được chữ ký. Khi nhóm có chứng chỉ, bật kiểm `publisherName`.

## Biến môi trường

| Biến | Ví dụ | Dùng ở |
|---|---|---|
| `VITE_API_BASE_URL` | `http://localhost:8080` | api client, CSP |
| `VITE_WS_BASE_URL` | `ws://localhost:8080` | STOMP, audio socket, CSP |
| `VITE_MINIO_PUBLIC_URL` | `http://localhost:9000` | CSP `img-src` cho ảnh đại diện. Phải trùng `MINIO_PUBLIC_ENDPOINT` của auth-service |
| `MEETMATE_LOG_LEVEL` | `info` | Main |
| `MEETMATE_DISABLE_UPDATER` | `1` | Main, bản dev và CI |
| `MEETMATE_PROFILE` | `minh` | Main, chỉ bản dev và `preview`: gọi `app.setPath('userData', ...)` với thư mục `MeetMate-<profile>` trước `requestSingleInstanceLock`, để chạy hai tài khoản trên một máy. Bản cài bỏ qua biến này |

Các biến `VITE_*` được thay lúc build, nên mỗi môi trường cần một bản build riêng.

## Kiểm thử

| Mức | Công cụ | Phạm vi |
|---|---|---|
| Unit | Vitest | `lib/focus`, adapters, schema Zod của IPC, parse deep link, khóa refresh |
| Component | Vitest + Testing Library | Bốn trạng thái của màn hình dữ liệu, nút ghi chống bấm đúp |
| E2E | Playwright `_electron` | Đăng nhập, vào phòng, nhận đoạn phiên âm, xuất biên bản, với backend chạy bằng docker compose |
| Thủ công | Windows 10, Windows 11 | Loopback, quyền camera, tray, deep link từ email Mailpit, cài và cập nhật |

Kiểm bảo mật trước khi phát hành:

- [ ] `window.require`, `window.process` không tồn tại trong renderer.
- [ ] Mở link `https:` trong phiên âm đi ra trình duyệt hệ thống, cửa sổ app không đổi trang.
- [ ] Gửi IPC sai kiểu tham số bị từ chối, main ghi log cảnh báo.
- [ ] `session.bin` mở bằng trình soạn thảo không đọc được token.
- [ ] Deep link có id không phải UUID bị bỏ qua.
- [ ] Log không có chuỗi `eyJ` (đầu JWT).
- [ ] Từ DevTools của worker `focus-vision`, `fetch` tới địa chỉ ngoài và tới file ngoài thư mục giao diện đều bị chặn.
- [ ] CPU trung bình dưới 15% khi bật giám sát và thu âm trên máy 4 nhân (NFR-04).
