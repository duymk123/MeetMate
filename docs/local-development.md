# Chạy MeetMate trên máy dev

Tài liệu này hướng dẫn chạy MeetMate trên máy Windows của thành viên nhóm. Có hai cách: chạy toàn bộ bằng Docker, hoặc chỉ chạy hạ tầng bằng Docker và chạy service đang sửa bằng IDE. Tài liệu cũng ghi tài khoản demo, cách kiểm hệ thống đã chạy đúng, cách dùng GPU của laptop nhóm và các lỗi hay gặp.

| Phiên bản | Ngày | Trạng thái |
|---|---|---|
| 0.1 | 2026-12-13 | Bản nháp, viết trước khi có code. Lệnh và tên file theo mục 19 COMMON-ARCHITECTURE và mục 13 SYSTEM-OVERVIEW; cập nhật khi các file compose được tạo ở giai đoạn 1 |

## Yêu cầu

| Công cụ | Phiên bản | Ghi chú |
|---|---|---|
| Windows | 10 hoặc 11, x64 | Desktop app chỉ hỗ trợ Windows (C09) |
| Docker Desktop | Có Compose v2, backend WSL 2 | Chạy hạ tầng và service |
| JDK | 21 | Build, chạy service Java |
| Node.js | 22.22 trở lên | Desktop app (React Router 8 cần bản này) |
| Python | 3.11 | Chạy ai-service ngoài Docker |
| Git | Bản bất kỳ | Repo chưa có `.gitattributes`. Giai đoạn 1 thêm file này với `*.sh text eol=lf` để script chạy trong container không bị lỗi CRLF |
| Tai nghe có mic | | Thử chế độ `PER_DEVICE` trên hai máy cạnh nhau mà không lọt tiếng |
| Webcam | Tùy chọn | Thử tín hiệu S2, S3 |
| GPU NVIDIA | Có trên cả 4 laptop của nhóm (C16) | STT chạy bằng GPU. Máy không có GPU NVIDIA đặt `STT_DEVICE=cpu` |

Chạy toàn bộ bằng Docker cần nhiều RAM vì có 7 MySQL, Kafka, Keycloak, MinIO và 8 service. Nhóm đo mức dùng thật khi có compose rồi ghi vào đây. Máy yếu dùng cách 2 và chỉ chạy các service cần cho việc đang làm.

## Lần đầu

1. Clone repo và tạo file môi trường:

   ```powershell
   git clone https://github.com/duymk123/MeetMate.git
   ```

   ```powershell
   Copy-Item .env.sample .env
   ```

2. Điền `.env`. Để trống biến nào thì tính năng đó tự tắt và báo lỗi rõ, service vẫn khởi động (mục 20 COMMON-ARCHITECTURE).

   | Biến | Bắt buộc | Giá trị khi dev |
   |---|---|---|
   | `MYSQL_ROOT_PASSWORD` | Không | Mặc định `root` |
   | `MINIO_ROOT_USER`, `MINIO_ROOT_PASSWORD` | Không | Mặc định trong `.env.sample` |
   | `LLM_PROVIDER`, `LLM_MODEL`, `LLM_API_KEY` | Để có tóm tắt, trích xuất, hỏi đáp | Key của nhà cung cấp LLM nhóm dùng. Thiếu thì ai-service trả `LLM_UNAVAILABLE` |
   | `LLM_INTERNAL_BASE_URL`, `LLM_INTERNAL_MODEL` | Không | Để trống nếu chưa có model nội bộ (C04) |
   | `EXTRACTION_DEFAULT_DUE_TIME` | Không | Mặc định `17:00` theo múi giờ nhóm khi biết ngày hạn nhưng thiếu giờ |
   | `TASK_SERVICE_URL` | Không | ai-service chạy trên host dùng `http://localhost:8084`, trong Compose dùng `http://task-service:8080` |
   | `STT_MODEL`, `STT_DEVICE`, `STT_COMPUTE_TYPE` | Không | `small`, `cuda`, `int8` (C16). Model đổi khi nhóm chốt |
   | `DIARIZATION_DEVICE` | Không | `cuda`. Đặt `cpu` khi thiếu VRAM |
   | `HF_TOKEN` | Để tách người nói | Token đọc của Hugging Face. Tài khoản cần chấp nhận điều khoản các model pyannote trên trang của model |
   | `LIVEKIT_URL`, `LIVEKIT_API_KEY`, `LIVEKIT_API_SECRET` | Để gọi video trong MeetMate | Lấy ở trang project của LiveKit Cloud, mục API Keys (C18). `LIVEKIT_URL` dạng `wss://<project>.livekit.cloud`. Bấm hiện secret rồi mới chép, đừng chép chuỗi dấu chấm. Thiếu thì meeting-service trả `CALL_SERVICE_UNAVAILABLE`, phòng họp vẫn chạy |
   | `VITE_API_BASE_URL`, `VITE_WS_BASE_URL` | Không | `http://localhost:8080`, `ws://localhost:8080` |
   | `MINIO_PUBLIC_ENDPOINT`, `VITE_MINIO_PUBLIC_URL` | Không | `http://localhost:9000`. Địa chỉ MinIO desktop với tới để hiện ảnh đại diện, hai biến phải trùng nhau |

   Không có `HF_TOKEN` thì chế độ `PER_DEVICE` vẫn chạy vì người nói lấy theo tài khoản. Các chế độ `HOST_LOOPBACK`, `ROOM`, `IMPORT` cần pyannote.

3. Cài phụ thuộc desktop:

   ```powershell
   npm --prefix desktop-app install
   ```

4. Lần chạy đầu, Docker tải image và ai-service tải model STT vào volume, nên mất lâu hơn các lần sau.

## Cách 1: chạy toàn bộ bằng Docker

Dùng khi chỉ làm desktop app, hoặc khi demo. Trên laptop của nhóm thêm file compose GPU để ai-service dùng GPU (mục "GPU trên laptop của nhóm"):

```powershell
docker compose -f docker-compose.yml -f docker-compose.gpu.yml up -d --build
```

Máy không có GPU NVIDIA bỏ `-f docker-compose.gpu.yml` và đặt `STT_DEVICE=cpu`.

```powershell
npm --prefix desktop-app run dev
```

Desktop dev mở cửa sổ Electron, renderer chạy trên Vite `http://localhost:5173`.

## Cách 2: hạ tầng bằng Docker, service bằng IDE

Dùng khi sửa backend. `docker-compose.local.yml` chạy Kafka, Kafka UI, Keycloak và Postgres của nó, Mailpit, MinIO, và 7 MySQL. COMMON-ARCHITECTURE mục 19.1 để MySQL cài trên máy; MeetMate đưa MySQL vào compose vì mỗi service một database với cổng riêng.

```powershell
docker compose -f docker-compose.local.yml up -d
```

Không chạy `docker-compose.yml` và `docker-compose.local.yml` cùng lúc vì trùng cổng.

Chạy service bằng IDE hoặc lệnh. Mỗi service Java đọc `.env` ở gốc repo qua `spring.config.import`, mặc định trong `application.yml` đã trỏ về cổng host:

| Service | Lệnh | Cổng | Database |
|---|---|---|---|
| api-gateway | `.\mvnw.cmd -pl api-gateway spring-boot:run` | 8080 | |
| auth-service | `.\mvnw.cmd -pl auth-service spring-boot:run` | 8081 | `meetmate_auth` tại 33101 |
| team-service | `.\mvnw.cmd -pl team-service spring-boot:run` | 8082 | `meetmate_team` tại 33102 |
| meeting-service | `.\mvnw.cmd -pl meeting-service spring-boot:run` | 8083 | `meetmate_meeting` tại 33103 |
| task-service | `.\mvnw.cmd -pl task-service spring-boot:run` | 8084 | `meetmate_task` tại 33104 |
| focus-service | `.\mvnw.cmd -pl focus-service spring-boot:run` | 8085 | `meetmate_focus` tại 33105 |
| notification-service | `.\mvnw.cmd -pl notification-service spring-boot:run` | 8086 | `meetmate_notification` tại 33106 |
| ai-service | Xem dưới | 8087 | `meetmate_ai` tại 33107 |

Gateway khi chạy bằng IDE trỏ tới `http://localhost:8081` đến `8087`. Service nào không chạy thì route tới service đó trả 503 `SERVICE_UNAVAILABLE`, các route khác vẫn dùng được.

Chạy ai-service:

```powershell
cd ai-service
```

```powershell
python -m venv .venv; .\.venv\Scripts\Activate.ps1; pip install -r requirements.txt
```

```powershell
alembic upgrade head; uvicorn app.main:app --port 8087 --reload
```

Biến khi chạy ngoài Docker, mặc định trong `app/config.py`:

| Biến | Giá trị host |
|---|---|
| `DB_URL` | `mysql+aiomysql://root:root@localhost:33107/meetmate_ai` |
| `KAFKA_BOOTSTRAP_SERVERS` | `localhost:29092` |
| `MINIO_ENDPOINT` | `localhost:9000` |
| `KEYCLOAK_ISSUER` | `http://localhost:8180/realms/meetmate` |
| `KEYCLOAK_JWK_SET_URI` | `http://localhost:8180/realms/meetmate/protocol/openid-connect/certs` |

Trong Docker, các biến này dùng tên container (`ai-db:3306`, `kafka:9092`, `minio:9000`, `keycloak:8080`). `KEYCLOAK_ISSUER` luôn là `http://localhost:8180/...` vì issuer phải trùng với giá trị trong token desktop nhận được.

## Cách 3: bật tất cả bằng một lệnh

Dùng khi MySQL cài trên máy và muốn nhẹ hơn cách 1. `chay-local.bat` ở gốc repo bật hạ tầng bằng Docker (không bật 7 MySQL và Kafka UI), build service Java có thay đổi, rồi chạy 7 service Java, ai-service và desktop trực tiếp trên máy. Service đang chạy sẵn, ví dụ bằng IDE, được bỏ qua.

Cần có trước: `DB_PORT`, `DB_USERNAME`, `DB_PASSWORD` trong `.env` (không đặt `DB_NAME`, `DB_URL` ở đây vì mọi service sẽ dùng chung một database); `ai-service\.venv`; database `meetmate_ai` và `DB_URL` trong `ai-service\.env`.

| Lệnh | Việc |
|---|---|
| `.\chay-local.bat` | Bật tất cả |
| `.\chay-local.bat -KhongAi` | Không bật ai-service, nhẹ máy hơn |
| `.\chay-local.bat -KhongDesktop` | Không mở desktop |
| `.\chay-local.bat -Build` | Luôn build lại service Java |
| `.\tat-local.bat` | Tắt những gì script đã bật và dừng hạ tầng, giữ dữ liệu. Thêm `-GiuDocker` để hạ tầng chạy tiếp |

Log nằm ở `logs\local`.

## Địa chỉ dev

| Công cụ | Địa chỉ | Đăng nhập |
|---|---|---|
| Gateway | http://localhost:8080 | Token người dùng |
| Keycloak admin | http://localhost:8180 | `admin` / `admin_dev_password` |
| Kafka UI | http://localhost:8089 | Không cần |
| Mailpit | http://localhost:8025 | Không cần. Mọi email (OTP, lời mời, nhắc hạn) nằm ở đây |
| MinIO console | http://localhost:9001 | `MINIO_ROOT_USER` / `MINIO_ROOT_PASSWORD` trong `.env` |
| MySQL | `localhost:33101` đến `33107` | `root` / `MYSQL_ROOT_PASSWORD` |

Kafka UI, Mailpit, MinIO và MySQL chỉ bind `127.0.0.1`, máy khác trong mạng không vào được (mục 19.2 COMMON-ARCHITECTURE).

## Keycloak

Realm `meetmate` được import từ `infrastructure/keycloak/meetmate-realm.json` khi Keycloak khởi động lần đầu.

| Thành phần | Giá trị |
|---|---|
| Realm role | `USER`, `ADMIN` |
| Audience của token người dùng | `meetmate-api` |
| Client cho đăng nhập | auth-service gọi password grant thay desktop (C08). Desktop không nói chuyện trực tiếp với Keycloak |
| Client service | Mỗi service gọi `/internal/**` có một client `client_credentials` với role `SVC_<TÊN>` (OpenAPI, scheme `serviceJwt`) |
| Secret client | Có mặc định trong `application.yml` cho dev. Môi trường khác truyền qua biến |

Sửa realm trong admin console không được lưu vào repo. Muốn giữ thì export realm, thay file JSON, commit, rồi `docker compose down -v` để import lại.

## Tài khoản demo

Chỉ dùng khi dev. Realm JSON tạo các tài khoản này trong Keycloak. Hồ sơ tương ứng nằm ở seed của từng service (`src/main/resources/db/demo/R__demo_seed.sql`), chỉ chạy khi bật profile `demo`. Docker Compose bật `demo` mặc định; chạy bằng IDE thì lấy `SPRING_PROFILES_ACTIVE` từ `.env`. `user_profiles.id` bằng `sub` cố định trong realm JSON, nên hai nơi khớp nhau sau mỗi lần import.

| Email | Mật khẩu | Vai trò | Dùng để thử |
|---|---|---|---|
| `admin@meetmate.local` | `Admin1234` | `ADMIN` | SCR-19, cấu hình AI, danh mục ứng dụng |
| `lan@meetmate.local` | `Demo1234` | `USER`, trưởng nhóm "Nhóm demo" | Tạo và chủ trì cuộc họp |
| `minh@meetmate.local` | `Demo1234` | `USER`, thành viên | Tham gia, nhận cảnh báo, giải trình |
| `ha@meetmate.local` | `Demo1234` | `USER`, thành viên | Người thứ ba trong cuộc họp |

Mật khẩu theo V02 (từ 8 ký tự, có chữ và số). Tên người khớp cuộc họp mẫu ở [docs/ai/examples/sprint-3](ai/examples/sprint-3/transcript.txt).

Bốn thành viên nhóm có tài khoản riêng trong "Nhóm MeetMate", mật khẩu ở [TAI-KHOAN.txt](../TAI-KHOAN.txt):

| Email | Vai trò | ID cố định |
|---|---|---|
| `duy@meetmate.vn` | `USER`, trưởng nhóm | `d0000000-0000-4000-8000-000000000001` |
| `minh@meetmate.vn` | `USER`, thành viên | `d0000000-0000-4000-8000-000000000002` |
| `truong@meetmate.vn` | `USER`, thành viên | `d0000000-0000-4000-8000-000000000003` |
| `nam@meetmate.vn` | `USER`, thành viên | `d0000000-0000-4000-8000-000000000004` |

Các tài khoản này nằm ở `infrastructure/keycloak/team-users.json`, do container `keycloak-init` nạp mỗi lần bật. Máy đã có dữ liệu Keycloak không cần `docker compose down -v`. Tài khoản đã có thì giữ nguyên mật khẩu.

Seed của team-service tạo "Nhóm demo" với Lan, Minh, Hà và cài đặt nhóm mặc định (giám sát mức `MEDIUM`, LLM `EXTERNAL_API`). Seed của notification-service chép email và tên hiển thị của các tài khoản vào `user_directory`. Không seed cuộc họp; tạo cuộc họp qua desktop để thử đúng luồng.

| Đối tượng | ID cố định |
|---|---|
| Lan | `11111111-1111-4111-8111-111111111111` |
| Minh | `22222222-2222-4222-8222-222222222222` |
| Hà | `33333333-3333-4333-8333-333333333333` |
| Admin | `99999999-9999-4999-8999-999999999999` |
| "Nhóm demo" | `aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa` |

ID của Lan, Minh, Hà và nhóm trùng mẫu ID ở [docs/kafka/events.md](kafka/events.md#mẫu-id-dùng-trong-ví-dụ).

Đăng ký tài khoản mới vẫn dùng được: OTP gửi tới Mailpit.

## Kiểm hệ thống đã chạy

| Kiểm | Cách | Kết quả đúng |
|---|---|---|
| Container | `docker compose ps` | Mọi container `healthy` hoặc `running`; `kafka-init`, `keycloak-init`, `minio-init` là `exited (0)` |
| Topic | Kafka UI, mục Topics | 29 topic nghiệp vụ và 5 DLQ; `transcript.segment-finalized` có 6 partition |
| Gateway | `Invoke-RestMethod http://localhost:8080/actuator/health` | `status` là `UP` |
| Keycloak | Mở admin console, chọn realm `meetmate` | Có 4 user demo và 4 user của nhóm |
| Đăng nhập | Desktop, đăng nhập `lan@meetmate.local` | Vào SCR-05, thấy "Nhóm demo" |
| Email | Bấm quên mật khẩu với `minh@meetmate.local` | Mailpit có email OTP |
| Realtime | Mở SCR-18 | Không có lỗi kết nối `/ws/realtime` trong DevTools |

## Thử luồng chính

Không có GPU vẫn thử được, phiên âm chậm hơn và kém chính xác hơn với model `small`.

1. Lan tạo cuộc họp trong "Nhóm demo", chế độ `PER_DEVICE`, bật giám sát.
2. Mở thêm một instance desktop đăng nhập Minh, tốt nhất trên máy thứ hai. Trên cùng một máy, chạy instance thứ hai từ bản build với hồ sơ riêng: `$env:MEETMATE_PROFILE="minh"; npm --prefix desktop-app run preview`. Hồ sơ riêng tách `session.bin` và khóa một instance của hai cửa sổ.
3. Lan bắt đầu họp, Minh đồng ý điều khoản và vào phòng.
4. Nói vài câu có giao việc và hạn, ví dụ các câu trong `transcript.txt` mẫu. SCR-11 hiện đoạn phiên âm.
5. Minh mở YouTube trong trình duyệt quá 3 phút. Minh thấy lời nhắc ở phút 1, Lan thấy số người bị cảnh báo tăng.
6. Lan kết thúc họp. Sau khi xử lý xong, Mailpit và SCR-18 có thông báo biên bản nháp; SCR-14 có công việc gợi ý; SCR-16 có báo cáo tập trung.

Thử không cần mic: tạo cuộc họp `IMPORT` ở SCR-20 với file audio mẫu (C16). File mẫu tự ghi, ngắn, không lấy từ cuộc họp thật.

## GPU trên laptop của nhóm

Theo C16, cả 4 máy của nhóm là laptop giống nhau và STT chạy trên GPU của chính các máy này.

| Mục | Giá trị |
|---|---|
| GPU | NVIDIA GeForce RTX 3050 Laptop, 4 GB VRAM |
| RAM | 16 GB |
| Driver, CUDA | 566.07, CUDA 12.7 (`nvidia-smi` ngày 2026-12-13) |
| Cấu hình STT khi dev | `STT_DEVICE=cuda`, `STT_COMPUTE_TYPE=int8`, `STT_MODEL=small` cho đến khi chốt model |
| Model STT chốt | Chưa có. Đo các ứng viên trong C16 rồi ghi vào đây |
| VRAM dùng khi chạy STT và pyannote | Chưa đo |
| RAM dùng khi chạy toàn bộ hệ thống | Chưa đo |

Chạy ai-service bằng GPU dễ nhất là trong Docker, thêm file compose bật GPU:

```powershell
docker compose -f docker-compose.yml -f docker-compose.gpu.yml up -d --build
```

Docker Desktop dùng GPU qua WSL 2 với driver NVIDIA trên Windows. Image ai-service dùng PyTorch 2.5.1, CUDA 12.4 và cuDNN 9. Kiểm ngay trong container đang chạy từ thư mục gốc repo:

```powershell
$gpu = @('compose', '-f', 'docker-compose.yml', '-f', 'docker-compose.gpu.yml')
docker @gpu exec -T ai-service nvidia-smi
docker @gpu exec -T ai-service python -c "import torch, ctranslate2; from app.config import get_settings; s=get_settings(); print(s.stt_device, s.stt_compute_type, s.diarization_device); assert s.stt_device == 'cuda' and torch.cuda.is_available() and torch.backends.cudnn.is_available() and ctranslate2.get_cuda_device_count() > 0; print(torch.cuda.get_device_name(0), torch.version.cuda, torch.backends.cudnn.version())"
Invoke-RestMethod http://localhost:8087/actuator/health
```

Kết quả mong đợi là tên GPU, phiên bản CUDA, cuDNN và trạng thái `UP`. Để kiểm riêng image khi chưa có MinIO hoặc Keycloak, chạy khối sau rồi dùng lại các lệnh kiểm ở trên. Chế độ này chỉ dành cho kiểm tra GPU bằng file cục bộ. Khi kiểm luồng họp thật cần đủ các service phụ thuộc.

```powershell
$gpu = @('compose', '-f', 'docker-compose.yml', '-f', 'docker-compose.gpu.yml')
docker @gpu up -d --wait ai-db kafka
docker @gpu up -d kafka-init
docker @gpu wait kafka-init
docker @gpu up -d --build --no-deps ai-service
```

Để kiểm cả bước suy luận, chạy [bài đo STT tiếng Việt](ai/evaluation.md#chạy-lại-từ-gốc-repo-bằng-powershell). Lần đầu tải trọng số vào volume `ai_models`.

Chạy ai-service ngoài Docker bằng GPU cần thêm thư viện cuBLAS và cuDNN 9 cho CUDA 12 theo hướng dẫn của faster-whisper, và PyTorch bản CUDA cho pyannote. Cách này chỉ dùng khi cần debug ai-service trong IDE.

Khi chạy STT:

- Cắm sạc. Chạy pin thì GPU laptop bị giới hạn công suất.
- Tắt bớt ứng dụng đang dùng GPU (trình duyệt nhiều tab, ứng dụng chat có tăng tốc phần cứng). Xem cột GPU Memory trong `nvidia-smi`.
- Lỗi `CUDA out of memory`: đặt `DIARIZATION_DEVICE=cpu` để pyannote chạy CPU, hoặc giảm `STT_MODEL`.

### Xem lại phiên âm và nghe audio (NAM-04)

Mở `/meetings/{meetingId}` trong desktop với tài khoản được mời vào cuộc họp đã kết thúc. Thêm `?segmentId={segmentId}` để cuộn đến đoạn bằng chứng. Nút **Nghe** chỉ xin URL khi bấm. Sau khi URL hết hạn, bấm lại để lấy URL mới.

- `MINIO_ENDPOINT` là địa chỉ ai-service đọc và ghi object trong mạng Docker. `MINIO_PUBLIC_ENDPOINT` là địa chỉ ký URL, mặc định `http://localhost:9000`. Đặt cùng nguồn với `VITE_MINIO_PUBLIC_URL` lúc build desktop. Khi chạy trên máy khác, dùng địa chỉ máy chủ mà desktop truy cập được.
- Đoạn trực tiếp dùng PCM mono 16 kHz. Nghe lại file nhập cần `ffmpeg` trong PATH của ai-service, image Docker đã có sẵn. File WAV tạm trong `meetmate-audio/playback/` được quét dọn mỗi phút theo mốc hết hạn. Không đưa URL ký vào log hay ảnh chụp lỗi.
- Trong `ai-service`, chạy `python -m pytest tests/test_playback.py -q`. Để chạy cả bài tích hợp, dùng MySQL thử riêng, đặt `DB_URL` trỏ tới đó rồi chạy `python -m alembic upgrade head`. Đặt `NAM04_TEST_DB_URL` bằng `DB_URL`, `NAM04_TEST_S3` trỏ tới MinIO thử và cấu hình `MINIO_ACCESS_KEY`, `MINIO_SECRET_KEY`. Bài kiểm tạo bucket tên ngẫu nhiên rồi dọn bucket đó.
- Từ gốc repo chạy `npm --prefix desktop-app test -- review-page csp.test` để kiểm SCR-12 và chính sách nguồn phát audio.

### Máy demo

Một trong 4 laptop. Máy này chạy toàn bộ hệ thống với file compose GPU và không dùng để tham gia cuộc họp demo.

| Mục | Giá trị |
|---|---|
| Người giữ máy | Chưa chọn |
| Địa chỉ trong mạng nhóm | Chưa có |

Các máy khác chỉ chạy desktop, trỏ tới máy demo:

| Ở đâu | Đổi gì |
|---|---|
| `.env` của máy thành viên | `VITE_API_BASE_URL=http://<địa chỉ máy demo>:8080`, `VITE_WS_BASE_URL=ws://<địa chỉ máy demo>:8080`, `VITE_MINIO_PUBLIC_URL=http://<địa chỉ máy demo>:9000` |
| `.env` của máy demo | `KC_HOSTNAME` và `KEYCLOAK_ISSUER` dùng địa chỉ máy demo thay `localhost`, vì issuer trong token phải trùng với địa chỉ service kiểm token. `MINIO_PUBLIC_ENDPOINT=http://<địa chỉ máy demo>:9000` để URL ảnh đại diện mở được từ máy khác |
| Tường lửa máy demo | Mở cổng 8080 và 8180 cho mạng nhóm. Không mở các cổng hạ tầng khác |

Kết quả đo NFR-01 và NFR-03 lấy trên máy demo (C16).

## Dọn và làm lại

| Việc | Lệnh |
|---|---|
| Dừng, giữ dữ liệu | `docker compose down` |
| Xóa sạch, import lại realm và seed | `docker compose down -v` |
| Xóa một database | `docker compose rm -sf meeting-db` rồi `docker volume rm meetmate_meeting_mysql_data` |
| Xóa phiên đăng nhập desktop | Đăng xuất, hoặc xóa `%APPDATA%\MeetMate\session.bin` |
| Xem log một service | `docker compose logs -f meeting-service` |

`down -v` xóa cả model STT đã tải. Lần chạy sau tải lại.

## Lỗi hay gặp

| Triệu chứng | Nguyên nhân thường gặp | Cách sửa |
|---|---|---|
| `port is already allocated` | Đang chạy compose khác, hoặc MySQL cài trên máy chiếm cổng | `docker compose ls`, dừng project kia. Đổi cổng host trong `.env` nếu cần |
| Service Java báo `401` với mọi request | `KEYCLOAK_ISSUER` lệch với issuer trong token | Issuer phải là `http://localhost:8180/realms/meetmate` ở cả Docker và IDE |
| Keycloak chưa `healthy` sau vài phút | Lần đầu import realm và tạo schema Postgres chậm | `docker compose logs -f keycloak`, chờ dòng `Listening on` |
| `kafka-init` `exited (1)` | Kafka chưa sẵn sàng hoặc script có dòng CRLF | Xem `docker compose logs kafka-init`; đổi `init-topics.sh` sang LF |
| Service không nhận message | Topic chưa có vì `kafka-init` lỗi | Sửa `kafka-init` rồi `docker compose up -d kafka-init` |
| `CUDA out of memory` trong log ai-service | STT và pyannote không vừa chung 4 GB VRAM | `DIARIZATION_DEVICE=cpu`, hoặc giảm `STT_MODEL` |
| Tách người nói lỗi `401` hoặc `GatedRepoError` | Thiếu `HF_TOKEN` hoặc chưa chấp nhận điều khoản model pyannote | Điền token, chấp nhận điều khoản trên Hugging Face |
| Phiên âm chậm, `transcriptionLagging` | ai-service chạy CPU vì không thấy GPU, hoặc laptop chạy pin | Xem log ai-service lúc khởi động có ghi thiết bị `cuda` không; cắm sạc; chạy lệnh kiểm GPU trong Docker ở mục GPU |
| Desktop không có tiếng | Windows chặn mic cho ứng dụng desktop | Cài đặt Windows, Quyền riêng tư, Microphone, bật "Cho phép ứng dụng desktop truy cập" |
| Desktop không bật camera | Như trên với Camera, hoặc ứng dụng họp khác đang giữ camera | Bật quyền; Zoom và Teams có thể giữ camera độc quyền |
| Phòng họp báo chưa gọi video được | Thiếu hoặc sai `LIVEKIT_*`, hoặc mạng chặn LiveKit | Xem log meeting-service lúc khởi động có dòng "LiveKit chưa dùng được" không; điền `.env` rồi chạy lại meeting-service. Mạng công ty có thể chặn UDP, thử mạng khác |
| Đăng nhập lại mỗi lần mở app | `safeStorage` không mã hóa được trên tài khoản Windows đó | Xem log main; xảy ra khi chạy bằng tài khoản không có hồ sơ người dùng đầy đủ |
| Không nhận email | Service gửi tới SMTP thật | Kiểm `MAIL_HOST=localhost`, `MAIL_PORT=1025` khi chạy IDE |
| Link `meetmate://` không mở app | Bản dev chưa đăng ký protocol | Chỉ bản cài từ `npm --prefix desktop-app run dist` đăng ký protocol; khi dev mở đường dẫn bằng tay |

## Quy ước khi dev

- Không commit `.env`, thư mục hồ sơ dev của desktop, model đã tải, file audio của cuộc họp thật.
- Không dùng tài khoản demo hay secret dev ở môi trường khác.
- Thêm biến môi trường mới thì thêm vào `.env.sample` kèm chú thích, và vào bảng ở mục "Lần đầu".
- Đổi cổng, thêm service hoặc thêm container thì sửa bảng cổng ở README, mục 4.5 SYSTEM-OVERVIEW và tài liệu này trong cùng commit.

## Tóm tắt sau họp (NAM-08)

Chạy `alembic upgrade head` trong `ai-service` trước khi chạy ứng dụng ngoài Docker. Migration `0003_summary` nạp bản sao prompt và schema v1 từ `alembic/templates`. Phiên bản mới cần migration riêng.

- `EXTERNAL_API` dùng `LLM_PROVIDER=openai` hoặc `groq` cùng `LLM_MODEL` và `LLM_API_KEY`. Chỉ đặt khóa trong môi trường chạy.
- `INTERNAL` dùng `LLM_INTERNAL_BASE_URL` (đến hết `/v1`) và `LLM_INTERNAL_MODEL`. Máy chủ cần hỗ trợ Chat Completions. Trong Docker Desktop có thể dùng `http://host.docker.internal:1234/v1` nếu máy chủ nội bộ chạy trên máy host ở cổng 1234.
- Nếu có bản ghi `ai_settings.global`, cấu hình bật/tắt, model và phiên bản prompt lấy từ đó. Không chuyển chế độ khi có lỗi.
- Đặt `LLM_CONTEXT_TOKENS` theo giới hạn ngữ cảnh nhỏ nhất của các model đã bật (mặc định 16384). `LLM_OUTPUT_TOKENS` dành cho đầu ra (2048). `SUMMARY_CHUNK_OVERLAP_SEGMENTS` là số đoạn lặp giữa hai phần (2).
- Sau `meeting.ended`, worker đợi 5 giây để chốt âm thanh cuối. SCR-08 tải tiến độ mỗi 5 giây tới khi hoàn tất hoặc thất bại. Sau `summary.generated` job chuyển sang `EXTRACTING` nếu cần trích xuất công việc, sau đó sang `COMPLETED`.

### Cấu hình AI ở SCR-19 (NAM-16)

Đăng nhập bằng tài khoản ADMIN, mở **Quản trị → AI**. Trước lần lưu đầu tiên, ai-service dùng các biến môi trường ở trên. Danh sách STT chỉ gồm model đã có trong thư mục cục bộ hoặc bộ nhớ đệm của faster-whisper mà tiến trình ai-service đọc được. Với Docker, kiểm tra model trong container.

**Gọi thử** kiểm tra chế độ đã lưu bằng dữ liệu mẫu. **Lưu cấu hình AI** kiểm tra từng chế độ đang bật bằng giá trị mới. Khi tắt một chế độ, desktop cần bản team-service có `llmModeCounts` để cảnh báo số nhóm bị ảnh hưởng. Job đang xử lý giữ cấu hình lúc bắt đầu.

Để kiểm thử API, đặt `NAM16_TEST_DB_URL` trỏ tới MySQL riêng đã chạy `alembic upgrade head`, rồi chạy `python -m pytest -q tests/test_admin_ai.py` trong `ai-service`. Test dùng máy chủ HTTP cục bộ và dữ liệu giả, không cần khóa LLM thật.

### Hạn lưu âm thanh ở SCR-19 (NAM-17)

Mở **Quản trị → Lưu trữ → Âm thanh cuộc họp**. Mặc định là 7 ngày sau khi kết thúc họp. Admin chọn từ 0 đến 30 ngày. Khi giảm hạn, kiểm tra cảnh báo trước khi lưu. Mức 0 đợi job AI hoàn tất (`COMPLETED`). Nếu chọn 0 cho cuộc họp đã hoàn tất, audio đến hạn ngay khi lưu.

Worker chạy trong ai-service lúc khởi động, khi lưu hạn mới, sau bước tạo kết quả và kiểm tra định kỳ mỗi 60 giây. Audio hết hạn bị chặn nghe lại ngay. Tăng thời hạn không khôi phục audio đã hết hạn. Worker xóa PCM, file nhập đã dùng và WAV nghe lại của cuộc họp. WAV tạo bởi phiên bản cũ tự hết hạn sau tối đa 5 phút.

Tài khoản MinIO của ai-service cần quyền liệt kê, xóa object, đọc/ghi tag và lifecycle trên bucket audio. Quy tắc `meetmate-expired-audio` chỉ áp dụng cho object bị lỗi khi xóa đã gắn tag `meetmate-expired=true`. MinIO tính từ ngày tạo object nên worker vẫn trực tiếp xóa theo mốc của cuộc họp. Với mức 0, quy tắc dự phòng dùng 1 ngày. Nếu MinIO lỗi, worker thử lại ở lần dọn sau.

Để kiểm tra bằng dữ liệu giả, đặt `DB_URL` và `NAM17_TEST_DB_URL` cùng trỏ tới MySQL riêng cho test. Đặt `NAM17_TEST_MINIO` bằng địa chỉ MinIO thử nghiệm cùng `MINIO_ACCESS_KEY` và `MINIO_SECRET_KEY` tương ứng. Trong `ai-service`, chạy `python -m alembic upgrade head` rồi `python -m pytest -q tests/test_retention.py`. Test tự tạo và dọn một bucket riêng.

### Kiểm thử độc lập

Đặt `DB_URL` và `NAM08_TEST_DB_URL` trỏ tới cùng một MySQL **riêng cho test**, chạy `alembic upgrade head`, sau đó `python -m pytest -q tests/test_summary.py`. Muốn chạy thêm `tests/test_summary_kafka.py`, đặt `NAM08_TEST_KAFKA` trỏ tới broker thử nghiệm riêng cho phép tự tạo topic. Test dùng đúng tên topic và consumer group của ứng dụng, chạy worker và publisher trên toàn bộ DB thử nghiệm. Không trỏ vào dữ liệu hoặc broker dùng chung.

## Trích xuất công việc (NAM-09)

Dùng migration `0003_summary` của NAM-08 và chạy cùng bản task-service đã cho phép `SVC_AI`. Lần đầu không cần gọi REST tới task-service. Sau khi nhận `actionitems.extracted`, task-service kiểm người phụ trách với team-service và lưu gợi ý kèm trích dẫn.

Khi chủ trì chọn tạo lại kèm trích xuất, meeting-service gọi `POST /internal/meetings/{meetingId}/reprocess` với `reextractTasks=true`. Worker dùng token dịch vụ gọi `GET /internal/tasks?meetingId=` để lấy tiêu đề và trạng thái các việc đã xử lý. Nếu không lấy được, worker không phát danh sách thay thế. Sau lỗi `EXTRACTION_FAILED` biên bản vẫn còn. Với `reextractTasks=false` chỉ tạo lại tóm tắt.

Trong `ai-service`, đặt `DB_URL` và `NAM09_TEST_DB_URL` cùng trỏ tới một MySQL riêng đã migrate. Chạy `python -m pytest -q tests/test_extraction.py tests/test_reprocess.py`. Test Kafka của NAM-08 đã kiểm cả `actionitems.extracted` và trạng thái `COMPLETED`. Chỉ chạy test đó với broker và DB riêng như mục trên.

## Tạo lại tóm tắt (NAM-10, UC-SUM-04)

Chủ trì gọi `POST /api/v1/meetings/{meetingId}/minutes/regenerate` trên meeting-service. Bỏ qua body hoặc gửi `{"reextractTasks":false}` để chỉ tạo lại tóm tắt. Chỉ meeting-service được gọi `POST /internal/meetings/{meetingId}/reprocess` với JWT dịch vụ, `requestedBy` và `reextractTasks`.

### Kiểm thử tự động

Trong `ai-service`, kích hoạt môi trường Python và đặt `NAM10_TEST_DB_URL` trỏ tới MySQL riêng cho test theo định dạng `mysql+aiomysql://...`. Chạy trong một cửa sổ PowerShell dành cho test.

```powershell
if (-not $env:NAM10_TEST_DB_URL) { throw 'Cần đặt NAM10_TEST_DB_URL trước' }
$env:DB_URL = $env:NAM10_TEST_DB_URL
$env:NAM09_TEST_DB_URL = $env:NAM10_TEST_DB_URL
python -m alembic upgrade head
python -m pytest -q tests/test_regenerate.py tests/test_reprocess.py -rs
```

Các test dùng phản hồi LLM giả lập. Kiểm tra kết quả để chắc chắn các ca dùng MySQL đã chạy. Hai yêu cầu đồng thời chỉ được nhận một lần. Nếu ghi outbox thất bại, giao dịch phải hoàn tác cả việc tăng `generation` và `reprocess_count`.

### Kiểm tra với meeting-service và Kafka

1. Dùng cuộc họp mẫu `ENDED` còn phiên âm, job đã `COMPLETED` và biên bản đã phát hành phiên bản 1. Gọi API tạo lại bằng tài khoản chủ trì.
2. Kiểm tra phản hồi `202` với `PENDING`. Worker dùng đoạn `FINAL` hiện tại, tên đã gán và chế độ LLM của cuộc họp. Worker bỏ qua STT kể cả với `ROOM`.
3. Sau `summary.generated`, kiểm tra `ai_results` có kết quả `SUMMARY` với `generation=2`. Khi chỉ tạo tóm tắt, lần này không phát `actionitems.extracted`. Trong DB của meeting-service, `minutes.latest_version_number` lên 2, `published_version_number` vẫn là 1 và trạng thái vẫn là `PUBLISHED`.
4. Kiểm tra khi job đang chạy (`409 PROCESSING_IN_PROGRESS`), hết 5 lượt (`409 REPROCESS_LIMIT_REACHED`) hoặc phiên âm hết hạn (`410 TRANSCRIPT_EXPIRED`). Khi không kết nối được ai-service, meeting-service trả `503 AI_SERVICE_UNAVAILABLE` và không trừ lượt.
