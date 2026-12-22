# Hướng dẫn cho desktop-app

File này cho người và AI agent viết code trong `desktop-app`. Đọc cùng [AGENTS.md](../AGENTS.md) ở gốc repo và [desktop.md](../docs/architecture/desktop.md). Khung do Trường giữ (NEN-DESK-01); mỗi người tự làm màn hình của use case mình.

## Chạy

Chạy các lệnh từ gốc repo.

| Việc | Lệnh |
|---|---|
| Cài | `npm --prefix desktop-app install`. Bước cài tự tải Electron |
| Chạy dev | `npm --prefix desktop-app run dev`. Cửa sổ Electron mở, renderer chạy trên Vite `http://localhost:5173`, sửa code renderer thì cửa sổ tự cập nhật |
| Kiểm trước khi mở PR | `npm --prefix desktop-app run lint`, `run test`, `run build` |
| Instance thứ hai với tài khoản khác | `$env:MEETMATE_PROFILE="minh"; npm --prefix desktop-app run preview`. Mỗi profile có thư mục `%APPDATA%\MeetMate-<profile>` riêng |
| Địa chỉ backend | `VITE_API_BASE_URL`, `VITE_WS_BASE_URL` trong `.env` ở gốc repo (mẫu ở `.env.sample`). Thiếu thì dùng Gateway `localhost:8080` |
| Dựng màn hình khi auth-service chưa chạy | SCR-01 bản dev có nút "Vào như USER", "Vào như ADMIN" với tài khoản giả, gọi mock không cần token. Bản build không có nút này |
| Thử đăng nhập thật khi auth-service chưa chạy | Mock `docs/api/auth-service-openapi.yaml` bằng Prism như dòng dưới. Prism không xoay vòng refresh token, nên kiểm tự làm mới bằng test trong `src/main/auth/auth-manager.test.ts` |
| Gọi API khi service chưa xong | Mock sinh từ OpenAPI, ví dụ `npx @stoplight/prism-cli mock docs/api/team-service-openapi.yaml`, rồi đặt `VITE_API_BASE_URL` trỏ tới mock |
| Thử deep link `meetmate://` | Bản dev không đăng ký `meetmate://` với Windows. Khi app đang chạy, trong thư mục `desktop-app` chạy `npx electron . meetmate://teams` (cùng `MEETMATE_PROFILE` với app đang chạy): instance thứ hai chuyển link cho app rồi thoát |

DevTools mở bằng `Ctrl+Shift+I` ở `run dev` và `run preview`; bản cài không có.

## Cấu trúc

```text
desktop-app/
├── electron.vite.config.ts      # build main, preload, renderer; alias @ và @shared; CSP
├── electron-builder.yml         # đóng gói, fuses
├── tooling/csp.ts               # CSP theo môi trường
├── resources/                   # model nhận diện khuôn mặt, đóng trong app
└── src/
    ├── main/                    # cửa sổ, bảo mật, IPC handler
    ├── preload/index.ts         # window.meetmate
    ├── shared/ipc.ts            # hợp đồng IPC dùng chung
    ├── shared/deep-link.ts      # bảng đường dẫn meetmate://, parseDeepLink
    └── renderer/
        ├── app/                 # routes.tsx, guards.tsx, nav.ts, layouts/, <miền>/<tên>-page.tsx
        ├── components/ui/       # shadcn/ui, sinh bằng CLI
        ├── components/features/ # component nghiệp vụ theo miền; meeting/mic-level-meter.tsx, focus/
        ├── audio/               # thu âm: session.ts (phiên gửi audio), devices.ts (chọn mic, mức mic), clock.ts;
        │                        # speech-activity.ts (có đang nói không, cho giám sát tập trung)
        ├── hooks/use-api.ts     # useSession, useHasRole, useAction
        ├── hooks/use-unread-count.ts
        ├── lib/api/             # client.ts, errors.ts, một file mỗi miền (auth.ts, teams.ts...)
        ├── lib/auth/            # session.ts, session-actions.ts (đăng nhập, đăng xuất), access-token.ts
        ├── lib/realtime/        # realtime.ts (STOMP, nối lại), connection.ts (kết nối dùng chung theo phiên),
        │                        # audio-stream.ts (/ws/audio, bộ đệm V09, nối lại), meeting-state.ts (kiểm MeetingStateMessage)
        ├── lib/notifications/   # khi nào hiện thông báo Windows, cuộc họp đang mở (A3)
        ├── lib/focus/           # monitor.ts (phiên giám sát), engine.ts (bộ đếm tín hiệu), outbox.ts (gửi cảnh báo),
        │                        # camera.ts, head-pose.ts (S2, S3), nudges.ts (lời nhắc), labels.ts (chữ hiển thị)
        ├── workers/             # focus-vision.worker.ts (MediaPipe)
        ├── lib/format.ts        # ngày giờ, thời lượng theo tiếng Việt
        ├── lib/deep-links.ts    # link:open từ main, RootLayout mở
        ├── lib/desktop.ts       # window.meetmate.notify, tray, link, capture, focus
        ├── lib/store.ts
        ├── schemas/forms.ts     # schema Zod của form
        └── types/
```

Import trong renderer dùng alias `@/` cho `src/renderer/` và `@shared/` cho `src/shared/`.

## Thêm một màn hình

1. Tạo trang ở `src/renderer/app/<miền>/<tên>-page.tsx`, export một component tên `XxxPage`. Miền theo mục 5.5 SYSTEM-OVERVIEW: `auth`, `teams`, `meetings`, `live`, `minutes`, `tasks`, `focus`, `settings`, `admin`.
2. Khai route trong `src/renderer/app/routes.tsx`:

   | Loại màn hình | Đặt route ở |
   |---|---|
   | Khách: SCR-02, SCR-03 | `children` của `AuthLayout`, trong nhánh `GuestOnly`, cạnh `login` |
   | Sau đăng nhập | `children` của `AppLayout`, trong nhánh `RequireAuth`, cạnh `teams` |
   | Chỉ ADMIN: SCR-19 | Bọc trong `{ element: <RequireRole role="ADMIN" />, children: [...] }` dưới `AppLayout` |

   ```tsx
   { path: 'teams/:teamId', element: <TeamDetailPage /> },          // SCR-06
   {
     element: <RequireRole role="ADMIN" />,
     children: [{ path: 'admin', element: <AdminPage /> }],         // SCR-19
   },
   ```

3. Đường dẫn của các màn hình mở được từ thông báo phải khớp bảng "Liên kết meetmate://" trong desktop.md: `teams`, `teams/:teamId`, `meetings/:meetingId`, `meetings/:meetingId/minutes`, `meetings/:meetingId/task-suggestions`, `meetings/:meetingId/focus-report`, `tasks/:taskId`, `focus/me`, `notifications`. Đường dẫn khác tự đặt trong miền của mình.
4. Màn hình chính của một miền thì thêm mục menu vào `src/renderer/app/nav.ts`. Mục chỉ cho ADMIN đặt `roles: ['ADMIN']`.
5. Component nghiệp vụ đặt trong `components/features/<miền>/`. File trang chỉ ghép component và đọc tham số route.
6. Trang chưa có màn hình thật dùng `ScreenPlaceholder` để giữ chỗ. Nút tài khoản dev trên SCR-01 giữ lại trong nhánh `import.meta.env.DEV` cho tới khi đăng nhập thật chạy được qua Gateway.
7. Test đặt cạnh file, tên `<tên>.test.tsx`, dùng Testing Library. Mẫu dựng router trong test ở `app/routes.test.tsx`.

App dùng hash router vì bản build chạy từ `file://`. Viết link bằng `<Link to="/teams">` hoặc `navigate('/teams')`, router tự thêm `#`.

## Gọi API

1. Endpoint của một miền đặt ở `src/renderer/lib/api/<miền>.ts`, gọi `api<T>(path, options)` của `lib/api/client.ts`. `path` tính từ `/api/v1` và khớp OpenAPI. Kiểu DTO đặt cạnh endpoint, đúng như OpenAPI; đổi sang kiểu giao diện trong `types/` bằng adapter.

   ```ts
   export const meetingApi = {
     create: (body: CreateMeetingDto, key: string) =>
       api<MeetingDto>('/meetings', { method: 'POST', body, headers: { 'Idempotency-Key': key }, errorMessages: meetingErrors }),
     listOfTeam: (teamId: string, page: number) => api<MeetingPage>('/meetings', { query: { teamId, page, size: 20 } }),
   }
   ```

2. Client tự gắn access token, gặp 401 thì lấy token mới và gửi lại một lần, vẫn 401 thì về SCR-01. Màn hình không đọc token và không gọi `window.meetmate`.
3. Lỗi luôn là `ApiError` có `code`, `status`, `retryAfterSeconds`, `remainingAttempts`, `fieldErrors`, `body`. `body` là cả body lỗi, dùng khi một mã lỗi có trường phụ riêng, như `anonymousSummary` trong `lib/api/focus.ts`. `message` là câu tiếng Việt lấy theo `code` từ `lib/api/errors.ts`. Mã lỗi riêng của miền khai trong `errorMessages` của file miền, như `teamErrors` trong `lib/api/teams.ts`.
4. Endpoint `security: []` (đăng ký, OTP, quên mật khẩu) truyền `auth: false`.
5. Nút ghi dùng `const { busy, run } = useAction()`: `run` chặn bấm đúp và báo lỗi bằng toast.
6. Mock fetch trong test như `app/teams/teams-flow.test.tsx`: `vi.stubEnv('VITE_API_BASE_URL', ...)` và `vi.stubGlobal('fetch', ...)`. Cần phiên thật thì dùng `test/fake-auth-bridge.ts`.

## Phiên đăng nhập

Main giữ refresh token và tự làm mới (C08). Renderer chỉ có access token trong bộ nhớ.

| Việc | Gọi |
|---|---|
| SCR-01 đăng nhập (UC-AUTH-02) | `login({ email, password, remember })` trong `lib/auth/session-actions.ts`. Lỗi ném `ApiError`: `INVALID_CREDENTIALS`, `ACCOUNT_TEMPORARILY_LOCKED` (kèm `retryAfterSeconds`), `ACCOUNT_DISABLED`, `IDENTITY_PROVIDER_UNAVAILABLE`, `VALIDATION_ERROR`, `NETWORK_ERROR`. Thành công trả `{ warning }`; `warning` khác null thì báo cho người dùng (E4). Guard tự mở trang định vào |
| SCR-02 đăng ký (UC-AUTH-01) | `authApi.requestRegisterOtp`, `authApi.verifyRegisterOtp` trong `lib/api/auth.ts` gọi thẳng REST; bước cuối gọi `register({ verificationToken, fullName, displayName, password })` trong `lib/auth/session-actions.ts` (IPC `auth:register`). Bước email và OTP dùng lại được: `components/features/auth/email-step.tsx`, `otp-step.tsx` |
| SCR-03 quên mật khẩu (UC-AUTH-04) | `authApi.requestPasswordResetOtp`, `verifyPasswordResetOtp`, `resetPassword` trong `lib/api/auth.ts`, gọi thẳng REST. Bước gửi mã luôn thành công (BR-AUTH-05): màn hình không nói email có tài khoản hay không |
| SCR-04 hồ sơ (UC-AUTH-05) | `app/settings/profile-page.tsx`, route `settings/profile`, mở từ mục "Hồ sơ" của menu tài khoản. Gọi `authApi.me`, `updateMe` (kèm `version`; `CONCURRENT_UPDATE` thì tải lại), `uploadAvatar` (multipart trường `file`), `changeMyPassword`. Lưu xong ghi đè cache `['me']` và gọi `session.setAuthenticated(toSessionUser(...))` để đầu trang đổi tên, ảnh. Ảnh đại diện là URL MinIO đã ký, CSP cho phép qua `VITE_MINIO_PUBLIC_URL` |
| Đăng xuất (UC-AUTH-03) | `logout()` trong cùng file, gọi từ menu tài khoản (`components/features/shell/account-menu.tsx`). Mục "Đăng xuất" của khay đi thẳng qua main; renderer nhận `auth:session-ended` như mọi lần đăng xuất, kết nối STOMP tự đóng. Hỏi lại khi đang trong cuộc họp `LIVE` (UC-AUTH-03 A1) thêm khi có phòng họp trực tiếp |
| Đọc người dùng hiện tại | `useSession()`, `useHasRole('ADMIN')` |
| Mở app | `main.tsx` gọi `bootstrapSession()`. Mất mạng thì màn hình chờ có nút "Thử lại" |

## Realtime và thông báo

Kết nối STOMP `/ws/realtime` tự mở khi đăng nhập, đóng khi đăng xuất, nối lại khi đổi token hoặc mất mạng (mục "Realtime" của desktop.md). Màn hình không mở kết nối riêng.

| Việc | Gọi |
|---|---|
| Nghe một topic | `realtime.subscribe(destination, onMessage, { onResync, onError })` từ `@/lib/realtime/connection`. Gọi trong `useEffect` và trả về hàm hủy nó trả |
| Payload | `onMessage` nhận JSON đã parse nhưng chưa kiểm. Kiểm bằng schema Zod trước khi dùng. Message chỉ là gợi ý làm mới, dữ liệu đúng lấy qua REST (DA-4) |
| Nối lại | `onResync` chạy mỗi lần STOMP nối được (nối lần đầu, sau khi mất mạng, sau khi đổi token), không chạy khi subscribe lúc đã nối. Màn hình vẫn tự tải dữ liệu qua REST khi mở; trong `onResync` thì gọi lại REST hoặc invalidate query để lấy phần bị lỡ: trạng thái cuộc họp, phiên âm từ đoạn cuối đã có |
| Mất quyền topic | `onError` chạy khi server trả `FORBIDDEN` cho `/topic/meetings/**`. Subscription đó đã bị bỏ, màn hình gọi REST để biết trạng thái mới |
| Số chưa đọc (chuông đầu trang, SCR-18) | `useUnreadCount()` trong `hooks/use-unread-count.ts`, trả số hoặc `undefined` khi chưa tải. `LiveNotifications` trong `AppLayout` đã cộng số khi có thông báo mới, đẩy số lên khay và hiện thông báo Windows. Màn hình không subscribe `/user/queue/notifications` lần nữa |
| Query key | `notificationKeys` trong `lib/api/notifications.ts`. Danh sách SCR-18 đặt key dưới `notificationKeys.lists` (`['notifications', 'list', ...]`) để tự tải lại khi có thông báo mới. Lưu tùy chọn thông báo xong thì invalidate `notificationKeys.preferences`, vì tùy chọn được cache 5 phút |
| Đánh dấu đã đọc | `notificationsApi.markRead(id)`, xong thì invalidate `notificationKeys.unreadCount` và `notificationKeys.lists`. Bấm thông báo Windows thì `app/layouts/root-layout.tsx` đã làm |
| Đang họp (UC-NOTI-01 A3) | Phòng họp gọi `setActiveMeeting(meetingId)` từ `lib/notifications/active-meeting.ts` khi vào phòng, `setActiveMeeting(null)` khi rời. Trong lúc đó thông báo Windows chỉ hiện cho cuộc họp này |
| Mở `Notification.link` ở SCR-18 | `parseDeepLink(link)` từ `@shared/deep-link` trả đường dẫn trong app, hoặc `null` khi link sai (không mở). Rồi `navigate(path)` |
| Test | Hub STOMP giả ở `test/fake-stomp.ts` (`FakeStompBroker`), mẫu dùng ở `components/features/shell/live-notifications.test.tsx` |

## Thu âm

Phòng họp gửi audio qua `/ws/audio` khi cuộc họp `LIVE` và `JoinResult.sendsAudio` đúng (mục "Thu âm" của desktop.md, UC-MEET-05 bước 5, UC-TRANS-01). Mỗi lúc chỉ có một phiên audio: mở phiên mới thì phiên cũ tự đóng. Phiên tự gửi token mới khi main làm mới token, tự đóng khi đăng xuất. Màn hình không mở mic hay WebSocket riêng.

| Việc | Gọi |
|---|---|
| Chọn mic ở SCR-10 | `useAudioInputs()` từ `@/audio/devices` trả `{ inputs, refresh }`, tự cập nhật khi cắm, rút thiết bị. Tên mic chỉ có sau khi người dùng cho phép mic: gọi `refresh()` khi `useMicLevel` báo `open`. Lưu lựa chọn bằng `setPreferredMic(deviceId)`, `null` là mic mặc định của Windows; đọc lại bằng `getPreferredMic()` |
| Thanh mức mic ở SCR-10 | `const mic = useMicLevel(deviceId, enabled)` rồi `<MicLevelMeter level={mic.level} />` từ `components/features/meeting/mic-level-meter.tsx`. `mic.error` là mã `CaptureError` (dòng "Lỗi mic"). Hook chỉ đo, không gửi audio; đặt `enabled` sai trước khi mở phiên audio, vì phiên tự mở mic |
| Độ lệch đồng hồ | Gọi `POST /meetings/{id}/join` với `onResponse: (info) => (clockOffsetMs = clockOffsetFrom(info))` (`clockOffsetFrom` ở `@/audio/clock`). Gateway chưa cho đọc header `Date` thì được 0, tức tin đồng hồ Windows |
| Vào phòng | `startAudioSession({ meetingId, startedAt: meeting.startedAt, captureMode: meeting.captureMode, deviceId: getPreferredMic(), clockOffsetMs, paused: meeting.status === 'PAUSED', muted, onEvent })` từ `@/audio/session`, sau khi `join` trả về |
| Lỗi mic | `startAudioSession` ném `CaptureError` có `code`: `MIC_PERMISSION_DENIED` (hướng dẫn mở cài đặt quyền mic của Windows), `MIC_NOT_FOUND` (mic đã chọn không còn: gọi lại với `deviceId: null`), `MIC_UNAVAILABLE`, `LOOPBACK_UNAVAILABLE`, `AUDIO_UNAVAILABLE`. Người dùng vẫn ở trong phòng, không gửi audio (UC-MEET-05 E5) |
| Tạm dừng, tiếp tục (UC-MEET-07) | Topic trạng thái báo `PAUSED`: `session.pause(offsetMs)` với `offsetMs` của `MeetingStateMessage`; `LIVE` lại: `session.resume()` |
| Nút "Tắt mic MeetMate" (UC-MEET-05 A5) | `session.setMuted(true)` hoặc `false`. Kết nối và mic vẫn mở |
| Rời phòng | `await session.stop()`. `activeAudioSession()` trả phiên đang chạy, ví dụ để hỏi lại khi đăng xuất giữa họp |
| Trạng thái kết nối, chỉ báo đang nói | `useStore(session.status)` (`connecting`, `streaming`, `reconnecting`, `stopped`) và `useStore(session.level)` (RMS 0 đến 1, mỗi 50 ms), `useStore` từ `@/lib/store` |
| Sự kiện `onEvent` | `partial` (bản tạm của chính người nói: `text`, `startMs`; không ghi ra log); `lagging` (UC-TRANS-01 A7); `dropped` (đầy bộ đệm 60 giây: hiện "Mất một phần âm thanh"); `mic-ended` (mic bị rút giữa họp: mở lại phiên với mic khác); `stopped` (phiên đã tự đóng, kèm `reason` ở dòng dưới) |
| Lý do `stopped` | `MEETING_ENDED` (4410, UC-TRANS-01 E3), `FORBIDDEN` (4403, rời phòng, E4), `RELOAD_STATE` (4409, `detail` là `CONSENT_REQUIRED`, `INVALID_STATE` hoặc `AUDIO_SOURCE_NOT_ALLOWED`: tải lại trạng thái cuộc họp), `DUPLICATE_STREAM` (4429, đã có luồng khác của người này), `PROTOCOL_MISMATCH` (ai-service đổi định dạng audio), `NO_SESSION` (hết phiên đăng nhập) |
| `HOST_LOOPBACK` | Phiên tự lấy thêm âm thanh hệ thống qua `capture:loopback-allow`. Màn hình không gọi `getDisplayMedia` |
| Test | Server `/ws/audio` giả ở `test/fake-audio-server.ts` (`FakeAudioServer`), mẫu dùng ở `audio/session.test.ts`: truyền `deps` thứ hai cho `startAudioSession` với `openCapture` giả |

## Giám sát tập trung

Theo [focus-engine.md](../docs/architecture/focus-engine.md). `focusMonitor` của `@/lib/focus/monitor` giữ một phiên giám sát cho cả app: tự mở phiên, đọc tín hiệu, nhắc, gửi cảnh báo, tạm dừng theo cuộc họp, và tự ngừng khi cuộc họp kết thúc, rời phòng hoặc đăng xuất. Màn hình không gọi `createFocusEngine`, không gọi `window.meetmate.focus`. Phần camera (S2, S3) chưa có: cuộc họp bật camera thì desktop báo server là máy này không đọc được hai tín hiệu đó.

| Việc | Gọi |
|---|---|
| Phần giám sát của SCR-11 (UC-FOCUS-02, 03, UC-FOCUS-06 A2) | `<LiveFocusPanel meetingId={...} />` từ `components/features/focus/live-focus-panel.tsx`: trạng thái, nút tạm dừng, lời nhắc, số người đang mất tập trung (chỉ chủ trì), "Cảnh báo của tôi". Component tự tải cuộc họp và bắt đầu giám sát khi `myStatus` là `JOINED` |
| Vào phòng, rời phòng | Gọi `join`, `leave` như thường. Component nghe `PARTICIPANT_JOINED`, `PARTICIPANT_LEFT` của chính người dùng trên topic trạng thái. Muốn giám sát chạy ngay sau `join` thì invalidate `focusKeys.meeting(meetingId)` của `@/lib/api/focus` |
| Biết đang giám sát hay không | `useStore(focusMonitor.state)`: `status`, `meetingId`, `signals`, `unavailable`, `cameraProblem`. Đầu trang đã hiện sẵn bằng `components/features/focus/monitor-indicator.tsx` |
| Camera cho S2, S3 | Tự mở khi cuộc họp bật camera và giám sát đang chạy, tự tắt khi tạm dừng, rời phòng, kết thúc. Màn hình khác không mở camera để giám sát. Ô xem trước ở SCR-10 tự mở luồng riêng và tắt khi rời phòng chờ |
| S4 biết người dùng đang nói | Tự đọc mức mic của `activeAudioSession()`. Màn hình không làm gì thêm |
| Mở báo cáo của cuộc họp, SCR-16 (UC-FOCUS-05) | Link tới `/meetings/:meetingId/focus-report`, chỉ hiện cho chủ trì sau khi cuộc họp kết thúc. Một người: thêm `/:userId` |
| Chủ trì xử lý giải trình trong SCR-16 (UC-FOCUS-08) | `<ResolveDisputeForm warning={...} onSettled={...} />` từ `components/features/focus/resolve-dispute-form.tsx`, chỉ cho cảnh báo `DISPUTED`. `onSettled` tải lại báo cáo |
| Test | Giả `window.meetmate.focus` bằng `installFakeAuthBridge` ở `test/fake-auth-bridge.ts` (`emitForeground`, `emitIdle`), mẫu dùng ở `app/live/live-focus.test.tsx` |

## Quy tắc

- Gọi REST qua `lib/api` (mục "Gọi API" ở trên). Component không gọi `fetch`, ESLint báo lỗi nếu gọi (DA-3).
- Màn hình dữ liệu có đủ 4 trạng thái: skeleton (`Skeleton`), rỗng, lỗi kèm nút thử lại, có dữ liệu (mục 17.5 COMMON-ARCHITECTURE).
- Nút ghi có trạng thái đang xử lý và không bấm đúp được (`useAction`). Hành động nguy hiểm có hộp thoại xác nhận.
- Form dùng React Hook Form và Zod, schema đặt trong `schemas/forms.ts`.
- Màu dùng token (`bg-primary`, `text-muted-foreground`, `border-border`), không viết mã màu trong component.
- Ẩn menu, nút theo vai trò (`useHasRole`) chỉ để UX. Backend mới quyết định quyền.
- Thông báo ngắn dùng `toast` của sonner.
- Thêm component shadcn/ui: chạy `npx shadcn@latest add <tên>` trong thư mục `desktop-app`. CLI bản mới import `cn` từ gói `cn`; giữ nguyên như CLI sinh ra.
- Thư viện cho renderer cài bằng `npm --prefix desktop-app install -D <gói>`. Vite gói renderer vào bản build nên thư viện renderer để ở `devDependencies`; `dependencies` chỉ cho thư viện main process cần lúc chạy.
- Không lưu token, audio, phiên âm, biên bản vào `localStorage` hay ra đĩa (mục "Lưu trên máy" của desktop.md).
- Không log token, mật khẩu, OTP, nội dung phiên âm hay biên bản (P13).

## Phần phải báo Trường trước khi sửa

| Muốn | Vì sao phải báo |
|---|---|
| Sửa `src/main`, `src/preload`, `src/shared/ipc.ts`, `electron.vite.config.ts`, `electron-builder.yml`, `tooling/` | Cấu hình bảo mật và hợp đồng IPC dùng chung cho cả app |
| Thêm kênh IPC (chọn file, thông báo Windows, ...) | Kênh phải có trong bảng IPC của desktop.md. Chưa có thì sửa desktop.md trước, trong cùng PR |
| Dùng quyền trình duyệt khác mic, camera và ghi clipboard, ví dụ đọc clipboard, thông báo trình duyệt | Main từ chối mọi quyền khác `media` và `clipboard-sanitized-write`; `display-capture` chỉ cấp trong lượt `capture:loopback-allow` của phiên audio. Sửa bảng "Cấu hình bảo mật Electron" của desktop.md trước |
| Gọi tới địa chỉ ngoài Gateway, nạp script hay ảnh từ mạng | CSP và bộ lọc mạng của main chặn. Sửa hai mục đó trong desktop.md trước |
| Nâng phiên bản `@mediapipe/tasks-vision` | Từ bản 1.0.0 thư viện tự gửi số liệu về Google (focus-engine.md, mục "S2, S3. Camera") |

## Bản dev, preview và bản cài

| Mục | `run dev` | `run preview` | Bản cài |
|---|---|---|---|
| Nguồn giao diện | `http://localhost:5173` | `out/renderer/index.html` | `index.html` trong `app.asar` |
| CSP | Thêm `'unsafe-inline'` cho script (react-refresh cần) và kết nối tới dev server | Đúng chuỗi trong desktop.md | Đúng chuỗi trong desktop.md |
| DevTools | Có | Có | Không |
| Nút tài khoản dev | Có | Không | Không |
| `MEETMATE_PROFILE` | Dùng được | Dùng được | Bỏ qua |
