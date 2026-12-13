# Khung code các service

Tài liệu này ghi khung code đã dựng cho api-gateway, 6 service Java và ai-service: thứ đã có, nằm ở đâu, thêm nghiệp vụ vào chỗ nào. Quy ước gốc ở mục 8, 9, 12, 13 COMMON-ARCHITECTURE. Khung chưa có controller, entity nghiệp vụ hay Kafka listener nào.

| Phiên bản | Ngày | Trạng thái |
|---|---|---|
| 0.1 | 2026-12-13 | Khung build được bằng `mvnw package`, unit test qua. Chưa chạy thử toàn bộ bằng Docker |

## Phiên bản

| Thành phần | Phiên bản |
|---|---|
| Spring Boot | 3.5.16, Java release 21 (image chạy `eclipse-temurin:21-jre`) |
| Spring Cloud | 2025.0.3, khai trong POM gốc |
| Lombok, MapStruct | 1.18.46, 1.6.3 (MapStruct sinh bean Spring) |
| Maven | Wrapper 3.3.4, Maven 3.9.16 |
| ai-service | Python 3.11, FastAPI, SQLAlchemy async, Alembic, aiokafka, PyJWT |

## Package của service Java

Mỗi service có package gốc `vn.meetmate.<tên>`, ví dụ `vn.meetmate.team`. Không có thư viện dùng chung: mỗi service giữ bản sao các lớp dưới.

| Package | Lớp có sẵn | Ghi chú |
|---|---|---|
| `common` | `Actor`, `ServiceCaller`, `BusinessRole`, `ErrorCode`, `ErrorResponse` | Thêm mã lỗi riêng của service vào `ErrorCode` theo OpenAPI |
| `config` | `SecurityConfig`, `SecurityProperties`, `CallerAuthenticationConverter` | Tất cả service |
| `config` | `KafkaConfig` | Service có consumer: meeting, task, focus, notification |
| `config` | `InternalClientConfig` | Một bean `RestClient` cho mỗi service được gọi, ví dụ `authServiceClient` |
| `exception` | `BusinessException`, `GlobalExceptionHandler` | |
| `entity` | `BaseEntity`, `OutboxEvent`, `ProcessedEvent` | `OutboxEvent` ở service phát, `ProcessedEvent` ở service nghe |
| `repository` | `OutboxEventRepository`, `ProcessedEventRepository` | |
| `messaging` | `KafkaTopics`, `OutboxWriter`, `OutboxPublisher` | `KafkaTopics.PRODUCED`, `CONSUMED`, `DLQ` theo docs/kafka/events.md |
| `messaging` | `EventDecoder`, `ProcessedEventClaimer`, `InvalidEventException`, `event.BusinessEvent` | Service có consumer |
| `client` | `ServiceTokenProvider` | Token `client_credentials`, cache tới 30 giây trước khi hết hạn |

Package `controller`, `dto`, `mapper`, `service`, `service/impl` tạo khi viết use case đầu tiên.

## Bảo mật

`SecurityConfig` của mỗi service mở quyền theo tiền tố path rồi `denyAll` phần còn lại:

| Path | Quyền |
|---|---|
| `GET /actuator/health` | Công khai |
| `/api/v1/admin/**` của service | `ADMIN` |
| Tiền tố công khai còn lại | `USER` hoặc `ADMIN` |
| `/internal/**` | Role `SVC_<TÊN>` của service trong `x-allowed-callers` |

Khi viết controller, thay luật tiền tố bằng luật theo method và path, như mục 9.7 COMMON-ARCHITECTURE. Quyền theo nghiệp vụ (thành viên nhóm, chủ trì) kiểm ở service layer.

`CallerAuthenticationConverter` đọc claim `azp`. Client có trong `meetmate.security.internal-clients` thành `ServiceCaller`. Token còn lại phải có đúng một role `USER` hoặc `ADMIN` và `sub` dạng UUID, thành `Actor`. Không thêm `meetmate-auth-service` vào `internal-clients`: token người dùng cũng mang `azp` đó vì auth-service đăng nhập thay desktop (C08).

Controller lấy người gọi bằng `@AuthenticationPrincipal Actor actor` hoặc `@AuthenticationPrincipal ServiceCaller caller`.

## Kafka

Phát một sự kiện: gọi `OutboxWriter.append` trong cùng transaction với thay đổi nghiệp vụ. `fields` phải chứa trường khóa (ví dụ `teamId`) bằng `key`, nếu thiếu thì `append` ném lỗi. `OutboxPublisher` đẩy mỗi giây, chỉ đánh `PUBLISHED` sau khi broker ACK.

```java
// Rút gọn: payload thật có đủ trường của team.member-invited trong docs/kafka/events.md.
Map<String, Object> fields = new LinkedHashMap<>();
fields.put("teamId", teamId);
fields.put("invitationId", invitationId);
fields.put("email", email);
outboxWriter.append(KafkaTopics.TEAM_MEMBER_INVITED, teamId, now, fields);
```

Nghe một topic: viết record implements `BusinessEvent` cho payload, rồi viết listener theo mẫu dưới. `EventDecoder` kiểm JSON, Bean Validation, `eventType` và key; sai thì ném `InvalidEventException` để `KafkaConfig` đưa thẳng vào DLQ. Lỗi khác retry 1, 2, 4 giây rồi vào DLQ với header `x-original-topic`, `x-error-code`.

```java
@KafkaListener(topics = KafkaTopics.TEAM_MEMBER_REMOVED)
@Transactional
public void onMemberRemoved(ConsumerRecord<String, String> record) {
    var event = decoder.decode(record.value(), TeamMemberRemovedEvent.class, record.topic(), record.key());
    if (!claimer.claim(event)) {
        return;
    }
    // xử lý nghiệp vụ trong cùng transaction với claim
}
```

Chưa có listener nào nên message phát trước khi có consumer vẫn nằm trong topic. Consumer group dùng `auto-offset-reset: earliest`, nên lần chạy đầu đọc lại từ đầu topic.

## REST nội bộ

`InternalClientConfig` tạo bean `RestClient` cho từng service được gọi, base URL lấy từ `meetmate.services.<tên>.base-url`. Interceptor gắn token của `ServiceTokenProvider`. Bên nhận trả 401 thì lấy token mới và gửi lại một lần.

| Service | Bean có sẵn |
|---|---|
| team | `authServiceClient`, `aiServiceClient`, `focusServiceClient` |
| meeting | `teamServiceClient`, `aiServiceClient`, `taskServiceClient` |
| task | `teamServiceClient` |
| focus | `meetingServiceClient` |
| notification | `authServiceClient`, `teamServiceClient`, `meetingServiceClient` |

auth-service không gọi service nào. `ServiceTokenProvider` của auth-service dùng service account của `meetmate-auth-service` để gọi Keycloak Admin API.

## Database và seed

| Mục | Vị trí |
|---|---|
| Schema | `src/main/resources/db/migration/V1__init.sql`, chép từ `docs/database/<service>/init.sql`. Đổi schema thì thêm `V2__...`, không sửa V1 đã chạy |
| Seed demo | `src/main/resources/db/demo/R__demo_seed.sql` của auth, team, notification. Chỉ chạy với profile `demo` |
| ai-service | `alembic/versions/0001_init.py` chạy `alembic/sql/0001_init.sql`, chép từ `docs/database/ai/init.sql` |

Hibernate chạy `ddl-auto: validate`: entity lệch bảng thì service không khởi động.

## ai-service

| File | Nội dung |
|---|---|
| `app/config.py` | Biến môi trường, mặc định trỏ về cổng host |
| `app/security.py` | Dependency `current_actor`, `require_admin`, `require_service("SVC_MEETING")` |
| `app/errors.py` | `BusinessError` và format lỗi chung |
| `app/messaging/outbox.py` | `append`, `claim`, `OutboxPublisher` chạy nền khi app khởi động |
| `app/clients/service_token.py` | Token `client_credentials` của `meetmate-ai-service` |
| `app/api/health.py` | `GET /actuator/health` |

Thư viện STT, pyannote, MinIO và LLM chưa có trong `requirements.txt`; thêm ở giai đoạn 2 cùng image có CUDA.

## Hạ tầng

| File | Nội dung |
|---|---|
| `docker-compose.yml` | Hạ tầng, 7 MySQL, 6 service Java, ai-service, Gateway |
| `docker-compose.local.yml` | Chỉ hạ tầng, lấy cấu hình từ `docker-compose.yml` bằng `extends` |
| `docker-compose.gpu.yml` | Cấp GPU NVIDIA cho ai-service, `STT_DEVICE=cuda` |
| `infrastructure/kafka/init-topics.sh` | 29 topic nghiệp vụ, 5 DLQ, retention theo docs/kafka/events.md |
| `infrastructure/keycloak/meetmate-realm.json` | Realm, role, 7 client, 4 tài khoản demo, khóa tạm sau 5 lần sai (V03) |
| `infrastructure/minio/init-buckets.sh` | Bucket `meetmate-audio`, `meetmate-avatars` |

Secret trong realm và `application.yml` chỉ dùng khi dev.

## Việc còn lại

| Việc | Ghi chú |
|---|---|
| Chạy thử toàn bộ bằng `docker compose up -d --build` | Chưa làm. Cần kiểm Flyway chạy được 7 file SQL, Keycloak import realm, Gateway kiểm token của user demo |
| `desktop-app/` | Chưa tạo |
| WebSocket `/ws/realtime`, `/ws/audio` | Gateway đã có route, service chưa có endpoint |
