# Tài nguyên đóng trong app

| File | Dùng ở | Nguồn | Giấy phép |
|---|---|---|---|
| `face_landmarker.task` | Giám sát S2, S3 (`src/renderer/workers/focus-vision.worker.ts`) | [Face Landmarker, float16, bản 1](https://storage.googleapis.com/mediapipe-models/face_landmarker/face_landmarker/float16/1/face_landmarker.task) của MediaPipe | Apache 2.0 |

SHA-256 của `face_landmarker.task`:

```text
64184e229b263107bc2b804c6625db1341ff2bb731874b0bcc2fe6544e0bc9ff
```

App đọc model từ gói cài, không tải lúc chạy. Đổi model thì sửa mã SHA-256 ở đây; `tooling/vision-package.test.ts` so hai bên.
