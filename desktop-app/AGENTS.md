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
| Dựng màn hình khi auth-service chưa chạy | SCR-01 bản dev có nút "Vào như USER", "Vào như ADMIN" với tài khoản giả. Bản build không có nút này |
| Gọi API khi service chưa xong | Mock sinh từ OpenAPI, ví dụ `npx @stoplight/prism-cli mock docs/api/team-service-openapi.yaml`, rồi đặt `VITE_API_BASE_URL` trỏ tới mock |

DevTools mở bằng `Ctrl+Shift+I` ở `run dev` và `run preview`; bản cài không có.

## Cấu trúc

```text
desktop-app/
├── electron.vite.config.ts      # build main, preload, renderer; alias @ và @shared; CSP
├── electron-builder.yml         # đóng gói, fuses
├── tooling/csp.ts               # CSP theo môi trường
└── src/
    ├── main/                    # cửa sổ, bảo mật, IPC handler
    ├── preload/index.ts         # window.meetmate
    ├── shared/ipc.ts            # hợp đồng IPC dùng chung
    └── renderer/
        ├── app/                 # routes.tsx, guards.tsx, nav.ts, layouts/, <miền>/<tên>-page.tsx
        ├── components/ui/       # shadcn/ui, sinh bằng CLI
        ├── components/features/ # component nghiệp vụ theo miền
        ├── hooks/use-api.ts     # useSession, useHasRole; NEN-DESK-02 thêm useAction và hook gọi API
        ├── lib/                 # store.ts, auth/session.ts; NEN-DESK-02 thêm lib/api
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
6. SCR-01 và SCR-05 đang là trang giữ chỗ (`ScreenPlaceholder`). Người làm màn hình thật thay nội dung trang. Riêng nút tài khoản dev trên SCR-01 giữ lại trong nhánh `import.meta.env.DEV` cho tới khi đăng nhập thật chạy được.
7. Test đặt cạnh file, tên `<tên>.test.tsx`, dùng Testing Library. Mẫu dựng router trong test ở `app/routes.test.tsx`.

App dùng hash router vì bản build chạy từ `file://`. Viết link bằng `<Link to="/teams">` hoặc `navigate('/teams')`, router tự thêm `#`.

## Quy tắc

- Gọi REST qua `lib/api` và hook trong `hooks/use-api.ts` (NEN-DESK-02). Component không gọi `fetch`, ESLint báo lỗi nếu gọi (DA-3).
- Màn hình dữ liệu có đủ 4 trạng thái: skeleton (`Skeleton`), rỗng, lỗi kèm nút thử lại, có dữ liệu (mục 17.5 COMMON-ARCHITECTURE).
- Nút ghi có trạng thái đang xử lý và không bấm đúp được (`useAction`, NEN-DESK-02). Hành động nguy hiểm có hộp thoại xác nhận.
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
| Dùng quyền trình duyệt khác mic và camera, ví dụ ghi clipboard | Main từ chối mọi quyền khác `media`. Sửa bảng "Cấu hình bảo mật Electron" của desktop.md trước |
| Gọi tới địa chỉ ngoài Gateway, nạp script hay ảnh từ mạng | CSP chặn. Sửa CSP trong desktop.md trước |

## Bản dev, preview và bản cài

| Mục | `run dev` | `run preview` | Bản cài |
|---|---|---|---|
| Nguồn giao diện | `http://localhost:5173` | `out/renderer/index.html` | `index.html` trong `app.asar` |
| CSP | Thêm `'unsafe-inline'` cho script (react-refresh cần) và kết nối tới dev server | Đúng chuỗi trong desktop.md | Đúng chuỗi trong desktop.md |
| DevTools | Có | Có | Không |
| Nút tài khoản dev | Có | Không | Không |
| `MEETMATE_PROFILE` | Dùng được | Dùng được | Bỏ qua |
