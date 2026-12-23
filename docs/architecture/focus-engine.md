# Focus engine

Focus engine là phần của desktop app phát hiện người tham gia làm việc riêng trong cuộc họp. Nó nhắc riêng người đó, và gửi cảnh báo lên focus-service khi tín hiệu kéo dài. Tài liệu này mô tả cách đọc tín hiệu, bộ đếm và ngưỡng, danh mục ứng dụng. Nó cũng ghi cách tính tỉ lệ tập trung trong báo cáo và các giới hạn về quyền riêng tư.

| Phiên bản | Ngày | Trạng thái |
|---|---|---|
| 0.1 | 2026-12-13 | Bản nháp, theo C05, C06, C13, V14 và đặc tả use case 0.2 |

Nguồn: [07-focus.md](../use-cases/07-focus.md) (UC-FOCUS-01 đến 08), UC-TEAM-06, UC-ADM-03, mục 5.3 và 8.3 SYSTEM-OVERVIEW, [focus-service-openapi.yaml](../api/focus-service-openapi.yaml), [database focus](../database/focus/README.md).

## Nguyên tắc

| Mã | Nguyên tắc | Nguồn |
|---|---|---|
| FE-1 | Ảnh camera, tên cửa sổ, tiêu đề tab, tên tiến trình không rời máy. Tên cửa sổ và tên tiến trình không rời main process | BR-FOCUS-01, P14 |
| FE-2 | Mỗi tín hiệu có bộ đếm riêng với hai ngưỡng: nhắc và cảnh báo. Không có điểm tập trung tổng hợp trong lúc họp | C06, V14 |
| FE-3 | Server chỉ biết cảnh báo, không biết lời nhắc | UC-FOCUS-03 |
| FE-4 | Khi không chắc, không phát tín hiệu. Ứng dụng không có trong danh mục không tạo S1 | BR-FOCUS-07 |
| FE-5 | Người được giám sát luôn thấy mình đang bị giám sát, tín hiệu nào đang bật, và tự tạm dừng được | UC-FOCUS-02, P15 |
| FE-6 | Thời gian cuộc họp `PAUSED` và thời gian tự tạm dừng không sinh tín hiệu | BR-FOCUS-08 |

SYSTEM-OVERVIEW mục 5.3 ghi focus engine "gộp tín hiệu thành điểm tập trung". Bản này chọn bộ đếm riêng cho từng tín hiệu thay cho một điểm gộp. Lý do: ngưỡng của V14 và schema `Threshold` trong OpenAPI đã tính theo từng tín hiệu; người bị nhắc cũng hiểu ngay vì sao bị nhắc. Con số tổng hợp duy nhất là tỉ lệ tập trung trong báo cáo sau họp (mục "Tỉ lệ tập trung").

## Thành phần

```mermaid
flowchart LR
    subgraph Main[Main process]
        WW[WindowWatcher<br/>foreground mỗi 2 giây]
        CL[AppClassifier<br/>danh mục + ngoại lệ]
        IDL[IdleWatcher<br/>powerMonitor]
    end
    subgraph Renderer
        MON[FocusMonitor<br/>vòng đời phiên]
        ENG[FocusEngine<br/>bộ đếm từng tín hiệu]
        Q[WarningOutbox<br/>hàng đợi gửi lại]
        SPK[SpeechActivity<br/>từ luồng mic]
        CAM[CameraWatch<br/>mở camera, tự thử lại]
        UI[SCR-11: chỉ báo, lời nhắc]
        API[lib/api]
    end
    subgraph Worker[Web Worker]
        VIS[focus-vision.worker<br/>MediaPipe Face Landmarker]
    end
    WW --> CL
    CL -->|IPC: kind, category, itemKey, matchedBy| MON
    IDL -->|IPC: idleSeconds| MON
    SPK --> MON
    CAM -->|luồng khung hình| VIS
    VIS -->|facePresent, yaw, pitch| CAM
    CAM --> MON
    MON <-->|mẫu tín hiệu, sự kiện| ENG
    MON --> UI
    MON -->|raise, end| Q
    MON -->|mở, tạm dừng, đóng phiên| API
    Q --> API
```

| Thành phần | Nơi chạy | Đường dẫn code | Việc |
|---|---|---|---|
| `WindowWatcher` | Main | `src/main/monitor/focus-monitor.ts`, `src/main/platform/win32/foreground-window.ts` | Đọc cửa sổ foreground (tên tiến trình, tiêu đề) mỗi 2 giây bằng Win32 API qua `koffi` |
| `AppClassifier` | Main | `src/main/monitor/app-classifier.ts` | Phân loại cửa sổ theo danh mục và ngoại lệ của cuộc họp. Chỉ trả loại, khóa mục và cách nhận ra qua IPC |
| `IdleWatcher` | Main | `src/main/monitor/focus-monitor.ts` | `powerMonitor.getSystemIdleTime()` mỗi 2 giây; sự kiện khóa màn hình |
| `FocusMonitor` | Renderer | `src/renderer/lib/focus/monitor.ts` | Mở, tạm dừng, đóng phiên; mỗi giây đưa mẫu tín hiệu cho `FocusEngine`, chuyển kết quả tới lời nhắc và `WarningOutbox`. Chạy ở mức app: rời SCR-11 sang màn hình khác thì giám sát vẫn chạy, đầu trang vẫn ghi "Đang được giám sát" |
| `WarningOutbox` | Renderer | `src/renderer/lib/focus/outbox.ts` | Gửi cảnh báo và mốc kết thúc, giữ lại khi mất mạng (UC-FOCUS-02 E3) |
| `SpeechActivity` | Renderer | `src/renderer/audio/speech-activity.ts` | Đo năng lượng tiếng nói từ luồng mic đang thu, trả mốc nói gần nhất |
| `CameraWatch` | Renderer | `src/renderer/lib/focus/camera.ts` | Mở camera, chuyển luồng khung hình sang worker, tự mở lại khi hỏng, giữ lý do không dùng được |
| `focus-vision.worker` | Web Worker | `src/renderer/workers/focus-vision.worker.ts` | Chạy Face Landmarker trên khung hình camera, bỏ khung ngay sau khi xử lý |
| `FocusEngine` | Renderer | `src/renderer/lib/focus/engine.ts` | Bộ đếm, ngưỡng, quyết định nhắc và cảnh báo. Hàm thuần nhận đồng hồ và tín hiệu từ ngoài vào, để test được |

Renderer không nhận tiêu đề cửa sổ hay tên tiến trình. Kênh IPC `focus:foreground` chỉ mang:

```ts
type ForegroundSample = {
  at: number;                       // epoch ms theo đồng hồ máy, FocusMonitor cộng độ lệch
  kind: 'MEETING' | 'ALLOWED' | 'RESTRICTED' | 'UNLISTED' | 'UNKNOWN';
  category: 'MEETING' | 'WORK' | 'SOCIAL' | 'VIDEO' | 'GAME' | 'OTHER' | null;
  itemKey: string | null;           // khóa mục danh mục, ví dụ "youtube"
  matchedBy: 'PROCESS' | 'TITLE' | null; // nhận ra theo tên tiến trình hay tiêu đề, để tính confidence
};
```

`UNKNOWN` là khi không đọc được cửa sổ (UC-FOCUS-02 E2), hoặc đọc được cửa sổ nhưng Windows không cho biết tên tiến trình. Trường hợp sau không xét tiêu đề, vì tài liệu Word tên "Kế hoạch YouTube" sẽ bị nhận nhầm.

## Vòng đời phiên giám sát

| Sự kiện | Focus engine làm | API |
|---|---|---|
| Người dùng `JOINED` vào cuộc họp `LIVE` có bật giám sát, kể cả vào lại | Mở phiên, nhận chính sách đã khóa và `catalogVersion`. Khác bản cache thì tải danh mục. `INVALID_STATE` ngay sau khi cuộc họp bắt đầu thì thử lại sau vài giây: focus-service chưa nhận `meeting.started` | `POST /focus/sessions`, `GET /focus/app-catalog` |
| Không dùng được camera (chưa cấp quyền, không có, ứng dụng khác đang giữ, quá 10 giây không có hình), hoặc quá 10 giây không đọc được cửa sổ hay thời gian không thao tác | Tắt tín hiệu đó, báo server. Đọc lại được thì bật lại và báo lần nữa. Camera hỏng thì SCR-11 ghi lý do; app tự thử lại mỗi 30 giây, khi cắm camera và khi bấm "Thử lại camera" | `PATCH /focus/sessions/{id}` với `unavailableSignals` |
| Cuộc họp `PAUSED` (nhận qua `/topic/meetings/{id}/state`) | Kết thúc mọi cảnh báo đang mở bằng mốc tạm dừng, xóa bộ đếm, ngừng đọc tín hiệu, tắt camera | `PATCH /focus/warnings/{id}` |
| Cuộc họp `LIVE` lại | Đọc tín hiệu lại từ đầu | |
| Người dùng bấm "Tạm dừng giám sát" | Như cuộc họp `PAUSED`: ngừng ngay trên máy rồi mới gọi API tạm dừng. Mất mạng thì gọi lại sau với đúng mốc đã bấm | `POST .../pause` |
| Người dùng bấm "Tiếp tục" | Đọc tín hiệu lại từ đầu | `POST .../resume` |
| Rời phòng, cuộc họp `ENDED`, đóng app | Gửi mốc kết thúc của các cảnh báo còn mở, rồi đóng phiên; cảnh báo nào chưa có mốc thì focus-service lấy mốc đóng phiên. Tắt camera | `POST .../close` |

Đóng app đột ngột thì không kịp gọi API. focus-service tự đóng phiên và cảnh báo khi nhận `participant.left` (heartbeat quá hạn) hoặc `meeting.ended`.

## Tín hiệu

| Mã | Điều kiện đúng | Nguồn dữ liệu | Khi nào chạy |
|---|---|---|---|
| S1 | Cửa sổ foreground là mục `RESTRICTED` | `ForegroundSample` | Luôn, trừ khi `UNKNOWN` |
| S2 | Không thấy khuôn mặt trong khung hình | Vision worker | Chỉ khi cuộc họp có `cameraEnabled` và máy có quyền camera |
| S3 | Thấy khuôn mặt nhưng đầu quay ra khỏi màn hình | Vision worker | Như S2 |
| S4 | Không có thao tác chuột, phím và không nói | `IdleWatcher`, `SpeechActivity` | Luôn |

Quan hệ giữa các tín hiệu, để một hành vi không sinh hai cảnh báo:

| Khi | Thì |
|---|---|
| S1 đúng | S4 coi là sai. Xem video không thao tác đã được S1 bắt |
| S2 đúng | S3 coi là sai. Không có khuôn mặt thì không có hướng đầu |
| S2 hoặc S3 đúng | S4 vẫn đếm riêng. Người rời máy thường cũng không thao tác, nhưng S4 có ngưỡng dài hơn nhiều |

### S1. Dùng ứng dụng ngoài cuộc họp

`AppClassifier` phân loại mỗi mẫu theo thứ tự:

1. Tiến trình của chính MeetMate: `MEETING`.
2. Tên tiến trình (không phân biệt hoa thường) khớp `processNames` của một mục danh mục: lấy mục đó.
3. Tiêu đề cửa sổ chứa một chuỗi trong `windowTitleKeywords` của một mục, không phân biệt hoa thường và cách gõ dấu tiếng Việt (so ở dạng NFC): lấy mục đó. Nhiều mục khớp thì lấy mục có chuỗi dài nhất.
4. Không khớp mục nào: `UNLISTED`.

Bước 2 đứng trước bước 3 để tài liệu Word tên "Kế hoạch YouTube" vẫn là Word. Trình duyệt không nằm trong `processNames` của mục nào, nên trang web được nhận theo tiêu đề tab ở bước 3.

Sau khi có mục:

| Mục | `kind` |
|---|---|
| Category `MEETING` | `MEETING` |
| Khóa mục có trong `appExceptions` của chính sách đã khóa | `ALLOWED` |
| Category `WORK` | `ALLOWED` |
| Category `SOCIAL`, `VIDEO`, `GAME`, `OTHER` | `RESTRICTED` |
| Không có mục | `UNLISTED`, không tạo S1 (FE-4) |

Category `WORK` không tạo S1. Dùng công cụ làm việc trong lúc họp có thể là làm việc riêng, nhưng cũng thường là ghi chép hoặc mở tài liệu đang bàn. Nhóm muốn chặt hơn thì cần quyết định mới trong decision log.

Đang chia sẻ màn hình trong cuộc gọi của MeetMate thì renderer đổi mẫu `RESTRICTED` thành `MEETING` trước khi đưa vào bộ đếm, nên S1 không chạy (C18). Dừng chia sẻ thì đếm lại từ đầu.

Màn hình khóa (`powerMonitor` sự kiện `lock-screen`) cho mẫu `UNLISTED`. Người khóa máy thì S4 sẽ đếm vì không có thao tác.

### S2, S3. Camera

| Mục | Giá trị khởi đầu | Ghi chú |
|---|---|---|
| Độ phân giải | 640x480, xin 15 khung mỗi giây. Trong cuộc gọi của MeetMate (C18): 960x540, 25 khung mỗi giây | Đủ cho Face Landmarker, giữ CPU thấp (NFR-04). Chromium giữ camera ở cỡ của lần mở đầu tiên, nên trong cuộc gọi giám sát xin đúng cỡ cuộc gọi dùng |
| Tần số xử lý | 2 khung mỗi giây | Khung đến trong lúc chờ bị bỏ |
| Thư viện | `@mediapipe/tasks-vision` ghim đúng bản 0.10.35 | Từ bản 1.0.0 thư viện tự gửi số liệu sử dụng về Google và bắt ứng dụng xin phép người dùng, trái với FE-1. `tooling/vision-package.test.ts` chặn việc nâng bản |
| Model | Face Landmarker, `numFaces = 1`, chế độ `IMAGE` trên CPU, bật `outputFacialTransformationMatrixes` | File model ở `desktop-app/resources/`, đóng gói trong app, không tải từ CDN lúc chạy |
| Khuôn mặt có mặt | Có kết quả với ngưỡng phát hiện và ngưỡng hiện diện 0,5 | Thư viện không trả điểm nhận diện, chỉ lọc theo ngưỡng |
| Quay đi (S3) | Góc yaw quá 35 độ hoặc pitch quá 25 độ. Hai góc tính theo hướng mặt trong ma trận biến đổi khuôn mặt, nên nghiêng đầu sang vai không tính | Người dùng nhìn màn hình thứ hai có thể bị tính là quay đi; xem "Giới hạn đã biết" |

Mọi giá trị trong bảng là giá trị khởi đầu. Ngưỡng góc đã đo thử ngày 2026-12-21 với một người, một webcam, mỗi tư thế 5 giây; số dưới đây là trung vị. Yaw dương là quay sang trái của người dùng, pitch âm là cúi xuống.

| Tư thế | Yaw | Pitch | S3 |
|---|---|---|---|
| Nhìn giữa màn hình | 2 | -1 | Không |
| Nhìn mép trái, mép phải, mép trên màn hình | 8, -11, -1 | -2, -1, 3 | Không |
| Nhìn bàn phím | 0 | -10 | Không |
| Quay sang màn hình thứ hai bên trái, bên phải | 19, -27 | -3, -4 | Không |
| Cúi xem điện thoại trên bàn | -2 | -27 | Có, chỉ hơn ngưỡng 1 đến 3 độ |
| Ra khỏi khung hình | | | S2: 9 trên 10 khung không thấy khuôn mặt |

Giữ 35 và 25 độ: không tư thế làm việc nào bị tính nhầm, và khi không chắc thì không phát tín hiệu (FE-4). Cần đo thêm với người khác và chỗ đặt webcam khác trước khi siết ngưỡng.

Worker chỉ gửi về renderer `{ at, facePresent, yaw, pitch }`, không gửi khung hình. Khung hình không được ghi ra đĩa, không vẽ lên đâu ngoài ô xem trước ở SCR-10 và ô "Camera của bạn" ở SCR-11, cả hai chỉ trên máy của chính người dùng. Ô "Camera của bạn" lấy hình từ chính luồng camera đang giám sát, nhãn đổi theo khung hình mới nhất ở mỗi nhịp 1 giây, không chờ ngưỡng: đang nhìn màn hình, không thấy bạn, không nhìn màn hình. Ẩn hình thì giám sát vẫn chạy.

### S4. Không tương tác

| Mục | Quy tắc |
|---|---|
| Mốc hoạt động gần nhất | Giá trị lớn nhất trong: lần thao tác cuối (`now - idleSeconds`), lần nói cuối, lần bấm "Tôi đang nghe" |
| Điều kiện đúng | Có mốc hoạt động gần nhất và S1 sai |
| Thời điểm bắt đầu tín hiệu | Mốc hoạt động gần nhất, không phải lúc vượt ngưỡng. Không sớm hơn lúc engine bắt đầu chạy hoặc chạy lại sau tạm dừng, và không sớm hơn lúc S1 kết thúc, để khoảng đã tính cho S1 không bị tính lại |
| Kết thúc | Có thao tác, có nói hoặc bấm "Tôi đang nghe" thì kết thúc ngay ở mốc đó, không chờ `clearAfterSeconds` |
| Nói | `SpeechActivity` coi là đang nói khi năng lượng khung audio vượt ngưỡng nền liên tục từ 300 ms, bỏ qua chỗ trũng tới 150 ms giữa hai âm tiết. Ngưỡng nền tự theo tiếng ồn của phòng; các số này là giá trị khởi đầu, cần đo. Chỉ dùng luồng mic đã mở để thu âm, không mở thêm mic |
| Máy không gửi audio | Ở `HOST_LOOPBACK`, `ROOM`, máy người tham gia có thể không thu mic. S4 khi đó chỉ dựa vào thao tác, và `confidence` thấp hơn |
| Máy chủ trì ở `HOST_LOOPBACK`, `ROOM` | Luồng thu có cả tiếng người khác, nên cả phòng đang nói thì máy này coi là đang nói và S4 ít khi đúng |

Ngưỡng của S4 dài hơn các tín hiệu khác (V14) vì người đang nghe cũng ít thao tác. Lời nhắc S4 có nút "Tôi đang nghe" (UC-FOCUS-03 A1).

## Bộ đếm và ngưỡng

Mỗi tín hiệu có một máy trạng thái riêng. Engine chạy mỗi giây một nhịp, đọc mẫu mới nhất của từng nguồn.

```mermaid
stateDiagram-v2
    [*] --> Clear
    Clear --> Counting: điều kiện đúng
    Counting --> Clear: điều kiện sai liên tục clearAfterSeconds
    Counting --> Nudged: đúng liên tục nudgeAfterSeconds
    Nudged --> Clear: điều kiện sai liên tục clearAfterSeconds
    Nudged --> Warned: đúng thêm warnAfterSeconds sau lời nhắc
    Warned --> Clear: điều kiện sai liên tục clearAfterSeconds, gửi endedAt
```

| Trạng thái | Việc làm khi vào |
|---|---|
| `Counting` | Ghi `startedAt` là lúc điều kiện bắt đầu đúng (với S4 là mốc hoạt động gần nhất) |
| `Nudged` | Hiện lời nhắc riêng (UC-FOCUS-03). Không gửi gì lên server |
| `Warned` | Sinh `clientEventId`, gửi cảnh báo với `startedAt` của lần `Counting`. Hiện "Cảnh báo đã được ghi nhận vào báo cáo cuộc họp" |
| `Clear` từ `Warned` | Gửi `endedAt` là lúc điều kiện đúng lần cuối, không phải lúc hết `clearAfterSeconds` |

`clearAfterSeconds` chống việc đổi cửa sổ thoáng qua làm bộ đếm về 0, ví dụ chuyển sang ứng dụng họp 1 giây rồi quay lại YouTube. Giá trị khởi đầu là 5 giây, cấu hình trong engine, chưa đưa vào chính sách cuộc họp. Lời nhắc chỉ hiện một lần mỗi lượt `Counting`.

Engine không đoán khi thiếu dữ liệu (FE-4):

| Trường hợp | Engine làm |
|---|---|
| Mẫu mới nhất của một nguồn cũ hơn 10 giây | Coi điều kiện của tín hiệu dùng nguồn đó là sai |
| Hai nhịp cách nhau quá 10 giây (máy ngủ, app treo) | Kết thúc mọi tín hiệu ở nhịp cuối trước khoảng đó, đếm lại từ đầu |
| Đổi giữa hai ứng dụng cùng là `RESTRICTED` | Vẫn là một lượt S1. Cảnh báo ghi category và `itemKey` của ứng dụng đang mở lúc tới ngưỡng cảnh báo |

### Ngưỡng theo mức (V14)

`nudgeAfterSeconds` là thời gian tín hiệu kéo dài trước khi nhắc. `warnAfterSeconds` là thời gian thêm sau lời nhắc trước khi cảnh báo; bằng 0 thì cảnh báo cùng nhịp với lời nhắc.

Tín hiệu chưa tới ngưỡng nhắc mà sai liên tục 5 giây thì đếm lại từ đầu. Với S2, S3 chỉ cần nhìn lại màn hình 2 giây, để vài lần liếc đi không cộng dồn thành cảnh báo ở ngưỡng 10 giây. S2, S3 đổi qua lại cho nhau (quay đầu nhiều nên khuôn mặt lúc thấy lúc không) không tính là nhìn lại.

Cảnh báo xảy ra ở giây thứ `nudgeAfterSeconds + warnAfterSeconds` kể từ khi tín hiệu bắt đầu.

| Mức | S1: nhắc / cảnh báo thêm | Cảnh báo sau | S4: nhắc / cảnh báo thêm | Cảnh báo sau |
|---|---|---|---|---|
| `LIGHT` | 120 / 240 giây | 6 phút | 600 / 600 giây | 20 phút |
| `MEDIUM` | 60 / 120 giây | 3 phút | 300 / 300 giây | 10 phút |
| `STRICT` | 30 / 60 giây | 90 giây | 150 / 150 giây | 5 phút |

S2, S3 ở cả ba mức: 10 / 0 giây, tức nhắc và cảnh báo cùng lúc khi kéo dài 10 giây. Với S1, S4: `MEDIUM` lấy đúng V14; `LIGHT` nhân đôi, `STRICT` giảm một nửa theo V14. Bảng này là giá trị seed của `focus_settings.levels`. Admin sửa được ở UC-ADM-03 trong khoảng 10 đến 1800 giây; riêng `warnAfterSeconds` của S2, S3 được để 0. Với mỗi tín hiệu, `nudgeAfterSeconds` và `warnAfterSeconds` so riêng: mức `STRICT` không lớn hơn `MEDIUM`, `MEDIUM` không lớn hơn `LIGHT`. focus-service chép ngưỡng của mức vào `meeting_focus_policies` lúc nhận `meeting.started`; admin sửa sau đó không đổi cuộc họp đang diễn ra.

```json
{
  "LIGHT":  { "S1_OFF_MEETING_APP": { "nudgeAfterSeconds": 120, "warnAfterSeconds": 240 }, "S2_ABSENT": { "nudgeAfterSeconds": 10, "warnAfterSeconds": 0 }, "S3_NOT_LOOKING": { "nudgeAfterSeconds": 10, "warnAfterSeconds": 0 }, "S4_IDLE_SILENT": { "nudgeAfterSeconds": 600, "warnAfterSeconds": 600 } },
  "MEDIUM": { "S1_OFF_MEETING_APP": { "nudgeAfterSeconds": 60, "warnAfterSeconds": 120 }, "S2_ABSENT": { "nudgeAfterSeconds": 10, "warnAfterSeconds": 0 }, "S3_NOT_LOOKING": { "nudgeAfterSeconds": 10, "warnAfterSeconds": 0 }, "S4_IDLE_SILENT": { "nudgeAfterSeconds": 300, "warnAfterSeconds": 300 } },
  "STRICT": { "S1_OFF_MEETING_APP": { "nudgeAfterSeconds": 30, "warnAfterSeconds": 60 }, "S2_ABSENT": { "nudgeAfterSeconds": 10, "warnAfterSeconds": 0 }, "S3_NOT_LOOKING": { "nudgeAfterSeconds": 10, "warnAfterSeconds": 0 }, "S4_IDLE_SILENT": { "nudgeAfterSeconds": 150, "warnAfterSeconds": 150 } }
}
```

### Ví dụ

Mức `MEDIUM`. Minh mở YouTube lúc 10:00:00 và quay lại Zoom lúc 10:04:20.

| Lúc | Sự kiện |
|---|---|
| 10:00:00 | S1 sang `Counting`, `startedAt = 10:00:00` |
| 10:01:00 | `Nudged`: "Bạn đang mở ứng dụng ngoài cuộc họp. Quay lại cuộc họp nhé" |
| 10:01:30 | Chuyển sang Zoom 2 giây rồi quay lại YouTube: chưa đủ 5 giây, vẫn `Nudged` |
| 10:03:00 | `Warned`: gửi cảnh báo S1, category `VIDEO`, `itemKey` `youtube`, `startedAt = 10:00:00` |
| 10:04:20 | Quay lại Zoom |
| 10:04:25 | Đủ 5 giây sai liên tục: `Clear`, gửi `endedAt = 10:04:20`. Thời lượng cảnh báo là 260 giây |

### Độ tin cậy

`confidence` gửi kèm cảnh báo cho biết engine chắc điều kiện đúng tới mức nào, không phải mức độ vi phạm. Giá trị khởi đầu, cần đo:

| Tín hiệu | Cách tính |
|---|---|
| S1 khớp theo tên tiến trình | 0,95 |
| S1 khớp theo tiêu đề cửa sổ | 0,85 |
| S2 | Tỉ lệ khung hình không thấy khuôn mặt từ lúc tín hiệu bắt đầu tới lúc cảnh báo, lấy theo nhịp mỗi giây của engine |
| S3 | Như S2, với tỉ lệ khung hình quay đi |
| S4 có dùng luồng mic | 0,6 |
| S4 chỉ dựa vào thao tác | 0,4 |

Báo cáo hiện `confidence` cho chủ trì cạnh từng cảnh báo. Hệ thống không bỏ cảnh báo nào theo `confidence`.

## Đồng hồ và mất mạng

| Vấn đề | Cách xử lý |
|---|---|
| Đồng hồ máy lệch | Lúc mở phiên, desktop lấy header `Date` của phản hồi, tính độ lệch với đồng hồ máy, cộng vào mọi `startedAt`, `endedAt` gửi đi. Chỉ tính một lần mỗi lượt vào phòng, vì đổi giữa chừng thì bộ đếm thấy đồng hồ nhảy. Không đọc được header thì tin đồng hồ máy |
| Mất mạng (UC-FOCUS-02 E3) | Engine vẫn chạy và nhắc. `WarningOutbox` giữ yêu cầu gửi cảnh báo và gửi kết thúc theo thứ tự, gửi lại sau 5, 10, 20 rồi mỗi 30 giây, hoặc ngay khi STOMP nối lại, với cùng `clientEventId` |
| Kết thúc trước khi cảnh báo gửi được | Outbox gửi cảnh báo kèm `endedAt` trong cùng yêu cầu (`RaiseWarningRequest.endedAt`) |
| Gửi muộn | focus-service nhận cảnh báo có `startedAt` trong khoảng `LIVE`, tới 5 phút sau khi cuộc họp kết thúc (UC-FOCUS-04 A3). Quá hạn đó thì outbox bỏ yêu cầu |
| Tín hiệu hết lúc mất mạng, phiên bị đóng trước khi gửi được | focus-service đóng cảnh báo bằng mốc đóng phiên. Có mạng lại trong hạn 5 phút trên, `PATCH /focus/warnings/{id}` với mốc sớm hơn được nhận một lần. Lỗi 404, 409 là kết quả cuối, outbox bỏ yêu cầu |
| Outbox lưu ở đâu | `localStorage` của renderer, khóa `meetmate.focus.outbox`: trường của `RaiseWarningRequest`, mã phiên, mã cảnh báo, mã người dùng và lần cuối còn thấy tín hiệu. Không có tên cửa sổ. Mục gửi xong thì xóa; chưa gửi được thì xóa 5 phút sau khi phiên đóng. Người khác đăng nhập trên máy này thì xóa hết |
| App tắt đột ngột khi có cảnh báo đang mở | Lần mở app sau, outbox gửi mốc kết thúc là lần cuối còn thấy tín hiệu (ghi xuống máy mỗi 10 giây) |

## Danh mục ứng dụng

Admin quản lý danh mục ở UC-ADM-03 (`app_catalog_items`). Mỗi lần sửa, `catalog_version` tăng; desktop so với bản cache khi mở phiên. Trưởng nhóm chọn ngoại lệ cho nhóm (UC-TEAM-06); ngoại lệ được chép vào cuộc họp lúc tạo.

| Quy tắc | Lý do |
|---|---|
| Mục trình duyệt web nhận theo `windowTitleKeywords`, không theo `processNames` | Tên tiến trình trình duyệt không cho biết trang nào đang mở |
| Chuỗi tiêu đề ưu tiên tên riêng của trang ("YouTube", "Facebook"), tránh từ chung ("video", "game") | Từ chung dễ khớp nhầm tài liệu làm việc |
| Mục `MEETING` có sẵn (`is_system`), admin không xóa được và không đổi được nhóm. Tên, tên tiến trình, từ khóa vẫn sửa được | BR-FOCUS-06 |
| Một tên tiến trình hay một từ khóa chỉ thuộc một mục đang dùng, so như `AppClassifier` (tên tiến trình không phân biệt hoa thường, từ khóa ở dạng NFC không phân biệt hoa thường) | Bộ phân loại gặp trùng thì lấy mục đầu tiên, kết quả sẽ tùy thứ tự các mục |
| Mỗi mục có ít nhất một tên tiến trình hoặc một từ khóa | Mục không có cả hai thì không khớp cửa sổ nào |
| Xóa mục chỉ đặt `active = FALSE`. Thêm lại cùng khóa thì bật lại dòng cũ với nội dung mới | Cảnh báo cũ vẫn hiện được tên; ngoại lệ của nhóm trỏ tới mục đã xóa tự mất vì team-service và desktop chỉ thấy mục đang dùng |
| Ứng dụng nhắn tin (Zalo, Messenger) để category `SOCIAL`. Nhóm dùng chúng cho công việc thì thêm vào ngoại lệ | Danh mục không có category riêng cho nhắn tin |

Danh mục seed đề xuất trong migration. Tên tiến trình là tên trên Windows; nhóm kiểm lại trên máy thật trước khi seed.

| `itemKey` | Tên | Category | `processNames` | `windowTitleKeywords` |
|---|---|---|---|---|
| `zoom` | Zoom | `MEETING` | `Zoom.exe` | |
| `teams` | Microsoft Teams | `MEETING` | `ms-teams.exe`, `Teams.exe` | |
| `google-meet` | Google Meet | `MEETING` | | `Google Meet`, `Meet -` |
| `vscode` | Visual Studio Code | `WORK` | `Code.exe` | |
| `ms-word` | Microsoft Word | `WORK` | `WINWORD.EXE` | |
| `ms-excel` | Microsoft Excel | `WORK` | `EXCEL.EXE` | |
| `ms-powerpoint` | Microsoft PowerPoint | `WORK` | `POWERPNT.EXE` | |
| `google-docs` | Google Docs, Sheets, Slides | `WORK` | | `Google Docs`, `Google Sheets`, `Google Slides` |
| `figma` | Figma | `WORK` | `Figma.exe` | `Figma` |
| `youtube` | YouTube | `VIDEO` | | `YouTube` |
| `netflix` | Netflix | `VIDEO` | | `Netflix` |
| `facebook` | Facebook | `SOCIAL` | | `Facebook` |
| `tiktok` | TikTok | `SOCIAL` | | `TikTok` |
| `zalo` | Zalo | `SOCIAL` | `Zalo.exe` | |
| `steam` | Steam | `GAME` | `steam.exe` | |
| `league-of-legends` | League of Legends | `GAME` | `LeagueClient.exe`, `League of Legends.exe` | |
| `shopee` | Shopee | `OTHER` | | `Shopee` |

## Tỉ lệ tập trung

focus-service tính báo cáo sau `meeting.ended` (UC-FOCUS-05). Mọi khoảng thời gian bị cắt vào khoảng cuộc họp `LIVE` của người đó.

| Đại lượng | Công thức |
|---|---|
| Khoảng được giám sát của một người | Các khoảng phiên `ACTIVE` (từ mở, mở lại hoặc tiếp tục tới tự tạm dừng hoặc đóng), trừ các khoảng cuộc họp `PAUSED` lấy từ `pauses` của `meeting.ended`. Khoảng rời phòng rồi vào lại không tính |
| `monitoredSeconds` | Tổng độ dài các khoảng được giám sát |
| `selfPausedSeconds` | Tổng độ dài các khoảng tự tạm dừng (`kind = SELF`), cắt vào khoảng `LIVE` |
| Khoảng mất tập trung của một cảnh báo | Từ `started_at` tới `ended_at` của cảnh báo, cắt vào khoảng được giám sát |
| `distractedSeconds[s]` | Tổng độ dài khoảng mất tập trung của các cảnh báo loại `s` |
| `warningCounts[s]` | Số cảnh báo loại `s` |
| Thời gian mất tập trung chung | Độ dài phần hợp của mọi khoảng mất tập trung, để S1 và S4 chồng lên nhau không bị tính hai lần |
| `focusRatio` | `(monitoredSeconds - thời gian mất tập trung chung) / monitoredSeconds`, làm tròn 3 chữ số |

Quy tắc thêm:

- Cảnh báo `DISMISSED` không vào bất kỳ đại lượng nào (UC-FOCUS-05).
- Người có `monitoredSeconds = 0` (mở phiên rồi tạm dừng ngay đến hết họp) không có dòng trong bảng báo cáo.
- Khi chủ trì bỏ một cảnh báo (UC-FOCUS-08 `DISMISS`), focus-service tính lại dòng `focus_participant_reports` của người đó trong cùng transaction.
- Khoảng mất tập trung tính từ lúc tín hiệu bắt đầu, không từ lúc vượt ngưỡng. Lời nhắc không có cảnh báo không vào báo cáo, vì server không biết.
- Bốn tín hiệu được tính như nhau trong `focusRatio`. "Trọng số thấp" của S4 ở mục 5.3 SYSTEM-OVERVIEW thể hiện qua ngưỡng dài hơn, không qua hệ số.
- `unavailableSignals` của phiên được chép vào báo cáo để SCR-16 ghi "Không có dữ liệu camera".

Ví dụ: Minh được giám sát 50 phút (3000 giây). Có cảnh báo S1 dài 260 giây và cảnh báo S4 dài 600 giây, chồng nhau 100 giây. Thời gian mất tập trung chung là 760 giây, `focusRatio = (3000 - 760) / 3000 = 0,747`.

Số liệu không tên giữ lại sau `review_deadline` (`anonymous_summary`) dùng cùng công thức, bỏ thêm các cảnh báo `DISPUTED` chưa xử lý (UC-FOCUS-08 A1).

## Quyền riêng tư

| Dữ liệu | Ở đâu | Đi đâu |
|---|---|---|
| Tiêu đề cửa sổ, tên tiến trình | Bộ nhớ main process, chỉ mẫu mới nhất | Không đi đâu. Không ghi log, không qua IPC sang renderer |
| Khung hình camera | Bộ nhớ Web Worker, từng khung | Không đi đâu. Bỏ ngay sau khi xử lý. Main chặn mọi yêu cầu mạng của worker ra ngoài Gateway, MinIO, LiveKit (mục "Cấu hình bảo mật Electron" của desktop.md). Camera của cuộc gọi trong MeetMate là một luồng khác, mở và tắt riêng (C18) |
| Kết quả nhận diện khuôn mặt | Bộ nhớ renderer | Không đi đâu, chỉ dùng cho bộ đếm |
| Âm lượng tiếng nói | Bộ nhớ renderer | Không đi đâu |
| Cảnh báo: loại, category, `itemKey`, thời điểm, `confidence` | Outbox trên máy, focus-service | focus-service; chủ trì thấy số người trong lúc họp, chi tiết sau họp (C06) |

Các quy tắc khác:

- Điều khoản cuộc họp (UC-MEET-04) liệt kê các tín hiệu sẽ bật và có ghi camera bật hay không (C05). Người chưa đồng ý không vào phòng, nên không có phiên giám sát.
- Cuộc họp tắt camera thì desktop không mở camera, không nạp MediaPipe (C05).
- SCR-11 luôn hiện "Đang được giám sát", tín hiệu đang bật, và nút tạm dừng (FE-5).
- Log của desktop chỉ ghi chuyển trạng thái bộ đếm theo mã tín hiệu và `clientEventId`, không ghi category hay `itemKey`.
- Người dùng xem được toàn bộ dữ liệu giám sát của mình (UC-FOCUS-06), giải trình được từng cảnh báo (UC-FOCUS-07).
- Dữ liệu chi tiết bị xóa sau `review_deadline` (BR-FOCUS-05, C13).

## Giới hạn đã biết

| Giới hạn | Ảnh hưởng | Cách giảm |
|---|---|---|
| Người dùng hai màn hình | Nhìn màn hình phụ có ứng dụng họp bị tính S3 nếu màn hình đó đặt lệch quá 35 độ | Ngưỡng 35 độ chừa đủ cho màn hình đặt cạnh nhau (đo được 19 và 27 độ); giải trình |
| Cửa sổ foreground không phải cửa sổ người dùng đang xem | Xem video ở màn hình phụ trong khi cửa sổ họp đang foreground không bị bắt | Chấp nhận. Engine không liệt kê mọi cửa sổ đang mở vì sẽ đọc nhiều dữ liệu riêng hơn |
| Tiêu đề tab bị trang web đổi | Trang không có tên trong tiêu đề thì không bị nhận | Chấp nhận theo FE-4 |
| Người nghe chăm chú nhưng không nói, không thao tác | S4 nhắc nhầm | Ngưỡng dài, nút "Tôi đang nghe", giải trình |
| Cúi nhìn giấy để ghi chép | Góc cúi như xem điện thoại nên bị tính S3, và chỉ 10 giây là thành cảnh báo | Admin tăng ngưỡng S3 ở SCR-19; giải trình |
| Ánh sáng yếu, đeo khẩu trang | S2 báo nhầm vì không thấy khuôn mặt | `confidence` thấp, giải trình |
| Chỉ có Windows (C09) | Module đọc cửa sổ dùng Win32 API | Làm macOS sau, cần quyền trợ năng và ghi màn hình |

## Kiểm thử

`FocusEngine` là hàm thuần: nhận chính sách, đồng hồ giả, và dòng mẫu tín hiệu; trả danh sách lời nhắc và lệnh gửi cảnh báo. Test viết theo kịch bản thời gian:

| Kịch bản | Kết quả mong đợi |
|---|---|
| Ví dụ YouTube ở trên | Một lời nhắc, một cảnh báo `startedAt 10:00:00`, `endedAt 10:04:20` |
| Mở YouTube 50 giây rồi quay lại | Không nhắc, không cảnh báo |
| Mở ứng dụng trong ngoại lệ của nhóm 10 phút | Không có S1 |
| Ứng dụng không có trong danh mục 10 phút | Không có S1 |
| Xem YouTube không thao tác 15 phút | Chỉ có S1, không có S4 |
| Không thao tác, không nói 10 phút, mức `MEDIUM` | Nhắc S4 ở phút 5, cảnh báo ở phút 10 với `startedAt` là lần thao tác cuối |
| Bấm "Tôi đang nghe" ở phút 6 | Bộ đếm S4 về 0, không cảnh báo |
| Cuộc họp `PAUSED` giữa lúc có cảnh báo mở | Cảnh báo kết thúc bằng mốc tạm dừng; sau `LIVE` lại, đếm từ đầu |
| Mất mạng lúc gửi cảnh báo, có mạng lại sau 2 phút | Cảnh báo gửi một lần với cùng `clientEventId` |
| Camera bị tắt quyền giữa họp | Gọi `PATCH /focus/sessions/{id}`, S2 và S3 ngừng, cảnh báo S2 đang mở được kết thúc |

`CameraWatch` và `openCamera` test bằng camera, worker giả (`lib/focus/camera.test.ts`). Phần nhận diện thật chạy trong Chromium: mở app với `--use-fake-device-for-media-stream --use-file-for-fake-video-capture=<file.mjpeg>` để phát hình mẫu thay webcam.

Đo ngày 2026-12-20 trên bản đóng gói, máy 20 nhân logic, camera giả 640x480, chưa bật thu âm: cả app dùng 6,7% một nhân, khi tắt camera còn 0,2%.

Kiểm CPU theo NFR-04 trên máy 4 nhân với camera bật, đo trung bình trong một cuộc họp 30 phút.
