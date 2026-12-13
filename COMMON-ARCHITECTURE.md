# Common Architecture — Bộ khung thiết kế hệ thống dùng lại cho dự án mới

Tài liệu này rút ra từ EventHub (hệ thống bán vé sự kiện, 7 service Spring Boot + 1 service Python + Next.js) và viết lại ở dạng tổng quát để làm khung cho dự án sau. Mỗi quy tắc đều có code thật trong EventHub làm chứng; đường dẫn tham chiếu ghi ở cuối từng mục để mở ra đối chiếu.

Trong code mẫu, thay `myapp` bằng tên dự án, `order` bằng tên service, `MyApp` bằng tên viết hoa. Những gì gắn với nghiệp vụ vé/sự kiện chỉ dùng làm ví dụ.

---

## Mục lục

1. [Cách dùng tài liệu này](#1-cách-dùng-tài-liệu-này)
2. [Nguyên tắc kiến trúc cốt lõi](#2-nguyên-tắc-kiến-trúc-cốt-lõi)
3. [Kiến trúc tổng thể](#3-kiến-trúc-tổng-thể)
4. [Tech stack chuẩn](#4-tech-stack-chuẩn)
5. [Quy trình khởi tạo dự án mới](#5-quy-trình-khởi-tạo-dự-án-mới)
6. [Cấu trúc repository](#6-cấu-trúc-repository)
7. [Ranh giới service và cách giao tiếp](#7-ranh-giới-service-và-cách-giao-tiếp)
8. [Backend: cấu trúc package và phân lớp](#8-backend-cấu-trúc-package-và-phân-lớp)
9. [Backend: code template từng lớp](#9-backend-code-template-từng-lớp)
10. [Quy ước dữ liệu và database](#10-quy-ước-dữ-liệu-và-database)
11. [Nhất quán dữ liệu giữa các service](#11-nhất-quán-dữ-liệu-giữa-các-service)
12. [Bảo mật: Identity Provider, JWT, S2S](#12-bảo-mật-identity-provider-jwt-s2s)
13. [API Gateway](#13-api-gateway)
14. [Quy ước REST API](#14-quy-ước-rest-api)
15. [Quy ước Kafka](#15-quy-ước-kafka)
16. [WebSocket realtime](#16-websocket-realtime)
17. [Frontend (Next.js)](#17-frontend-nextjs)
18. [Service viết bằng ngôn ngữ khác (Python)](#18-service-viết-bằng-ngôn-ngữ-khác-python)
19. [Hạ tầng, Docker và cách chạy](#19-hạ-tầng-docker-và-cách-chạy)
20. [Cấu hình, biến môi trường và secret](#20-cấu-hình-biến-môi-trường-và-secret)
21. [Logging và vận hành](#21-logging-và-vận-hành)
22. [Tài liệu dự án](#22-tài-liệu-dự-án)
23. [Workflow, Git và kiểm chứng](#23-workflow-git-và-kiểm-chứng)
24. [Checklist](#24-checklist)
25. [Anti-pattern cần tránh](#25-anti-pattern-cần-tránh)

---

## 1. Cách dùng tài liệu này

- **Bắt đầu dự án mới:** đọc mục 2–7, làm theo mục 5 từng bước, rồi chép template ở mục 9, 17, 19.
- **Thêm service:** mục 8, 9, 19 và checklist 24.1.
- **Thêm endpoint / topic / bảng:** checklist 24.2–24.4.
- **Review code:** mục 25 và các checklist.

Thứ tự ưu tiên khi các nguồn mâu thuẫn (EventHub áp dụng và nên giữ):

1. Xác nhận trực tiếp mới nhất của chủ dự án (ghi vào decision log, mục 22).
2. Tài liệu yêu cầu/báo cáo gốc.
3. Hợp đồng đã chốt: OpenAPI, Kafka contract, DDL/migration.
4. Tài liệu kế hoạch cũ.

Code không tự chứng minh yêu cầu; tài liệu kế hoạch không chứng minh code đã có.

---

## 2. Nguyên tắc kiến trúc cốt lõi

| # | Nguyên tắc | Hệ quả cụ thể |
|---|---|---|
| P1 | **Database per service** | Mỗi service một DB riêng. Không JOIN, không FK vật lý, không JPA association xuyên service. ID của service khác chỉ là UUID "mềm". |
| P2 | **Một điểm vào duy nhất** | Client chỉ gọi API Gateway với `/api/v1/**`. `/internal/**` không bao giờ được route công khai. |
| P3 | **Identity tách riêng** | IdP (Keycloak) giữ mật khẩu, phiên, token, role. Hệ thống không tự ký JWT, không lưu `password_hash`/`refresh_tokens`. |
| P4 | **Không tin client** | `userId`, role, giá, tổng tiền, kết quả thanh toán không bao giờ lấy từ body/header client. Lấy từ JWT đã xác minh hoặc dữ liệu server. |
| P5 | **Deny by default** | Gateway và từng service đều có danh sách quyền theo method + path, cuối cùng là `anyRequest().denyAll()`. |
| P6 | **Phòng thủ nhiều lớp** | Gateway chặn sai role sớm; service vẫn tự kiểm lại role, quyền sở hữu và trạng thái. |
| P7 | **Đồng bộ khi cần trả lời ngay, bất đồng bộ cho phản ứng phụ** | REST cho giữ chỗ/xác nhận/kiểm tra quyền; Kafka cho thông báo, báo cáo, projection. |
| P8 | **Không distributed transaction** | Dùng idempotency, CAS, outbox, bù trừ (compensation) và đối soát (reconciliation). |
| P9 | **Mọi thao tác có thể lặp lại an toàn** | API ghi quan trọng nhận `Idempotency-Key`; API nội bộ idempotent theo khóa nghiệp vụ; consumer dedup theo `messageId`. |
| P10 | **Hợp đồng trước, code sau** | OpenAPI, Kafka contract, DDL viết và chốt trước; code bám hợp đồng. Đổi hợp đồng thì sửa tài liệu cùng thay đổi. |
| P11 | **Schema do migration quản lý** | Flyway `V<n>__*.sql`, Hibernate `ddl-auto: validate`. Không sửa migration đã chạy. |
| P12 | **Lỗi có mã ổn định** | Mọi lỗi REST có dạng `{code, message, timestamp, path}`. Client hiển thị theo `code`, không theo `message`. |
| P13 | **Không lộ dữ liệu nhạy cảm** | Không log token, mật khẩu, payload cá nhân, QR, ảnh. Không trả stacktrace. |

---

## 3. Kiến trúc tổng thể

```mermaid
flowchart TB
    Browser[Web client - Next.js] -->|HTTPS /api/v1/**, /ws/**| GW[API Gateway<br/>Spring Cloud Gateway WebFlux]
    GW -->|JWT đã kiểm| AUTH[Auth Service<br/>facade IdP + hồ sơ]
    GW --> SVC_A[Service A]
    GW --> SVC_B[Service B]
    GW --> SVC_C[Service C]
    GW --> NOTI[Notification Service]
    GW --> ANA[Analytics Service]
    AUTH -->|password grant, admin API| IDP[(Keycloak<br/>+ Postgres riêng)]
    SVC_B -->|REST /internal/** + token client_credentials| SVC_A
    SVC_A -->|REST /internal/**| SVC_C
    SVC_A -->|Outbox → Kafka| BUS{{Kafka}}
    SVC_B -->|Outbox → Kafka| BUS
    BUS --> NOTI
    BUS --> ANA
    NOTI --> SMTP[SMTP / Mailpit]
    ANA -->|STOMP qua Gateway| Browser
    SVC_B -->|redirect + IPN có chữ ký| PAY[Payment provider]

    AUTH --- DB1[(MySQL auth)]
    SVC_A --- DB2[(MySQL A)]
    SVC_B --- DB3[(MySQL B)]
    SVC_C --- DB4[(MySQL C)]
    NOTI --- DB5[(MySQL notification)]
    ANA --- DB6[(MySQL analytics)]
```

Ánh xạ sang EventHub: A = Ticket, B = Order, C = Event; Face Service (Python) là một service phụ được Ticket gọi qua `/internal/**`.

### 3.1. Vai trò từng loại thành phần

| Thành phần | Trách nhiệm | Không làm |
|---|---|---|
| API Gateway | CORS, xác minh JWT lần 1, chặn sai role, sinh `X-Request-Id`, xóa header danh tính giả, route, timeout | Không chứa nghiệp vụ, không có DB, không retry request ghi |
| Auth Service | API tài khoản riêng của hệ thống (login/register/OTP/refresh/logout/profile/admin users), gọi IdP phía sau, đặt refresh token vào cookie HttpOnly | Không tự ký token, không lưu mật khẩu |
| Service nghiệp vụ | Sở hữu dữ liệu và máy trạng thái của domain, kiểm tra role + sở hữu + invariant | Không đọc DB của service khác |
| Notification | Consumer Kafka → email/in-app, quản lý template | Không quyết định nghiệp vụ |
| Analytics | Consumer Kafka → read model (projection), dashboard, WebSocket push | Không là nguồn sự thật |
| IdP (Keycloak) | Người dùng, mật khẩu, phiên, role, client cho từng service | — |
| Kafka | Event bus, DLQ | Không dùng thay REST cho thao tác cần trả lời ngay |

---

## 4. Tech stack chuẩn

| Tầng | Công nghệ | Phiên bản trong EventHub |
|---|---|---|
| Ngôn ngữ backend | Java | release 21 (build bằng JDK 23, chạy JRE 21) |
| Framework | Spring Boot (parent POM) | 3.5.x |
| Gateway | Spring Cloud Gateway Server WebFlux | Spring Cloud 2025.0.x |
| Bảo mật | Spring Security + OAuth2 Resource Server (JWT RS256) | — |
| Persistence | Spring Data JPA + Hibernate, MySQL Connector/J | MySQL 8.4 |
| Migration | Flyway (`flyway-core`, `flyway-mysql`) | — |
| Messaging | Spring Kafka, Kafka KRaft (không Zookeeper) | Kafka 3.8.1 |
| Mail | Spring Mail; Mailpit khi dev | Mailpit 1.20 |
| Codegen | Lombok, MapStruct (+ `lombok-mapstruct-binding`) | Lombok 1.18.46, MapStruct 1.6.3 |
| IdP | Keycloak (DB Postgres riêng) | Keycloak 26.x, Postgres 17 |
| Service phụ | Python FastAPI + Uvicorn, PyJWT, PyMySQL | FastAPI 0.115 |
| Frontend | Next.js App Router, React, TypeScript strict | Next 16, React 19, TS 5.9 |
| UI | Tailwind CSS 4, shadcn/ui (Radix), lucide-react, Framer Motion, sonner | — |
| State/data | TanStack Query 5 | — |
| Form | React Hook Form + Zod | — |
| Container | Docker, Docker Compose v2 | — |
| Build | Maven Wrapper (multi-module), npm | — |

Quy tắc: không thêm thư viện ngoài danh sách khi chưa nêu lý do. Version của annotation processor khai báo tập trung ở POM gốc.

---

## 5. Quy trình khởi tạo dự án mới

Làm theo thứ tự; mỗi bước có đầu ra cụ thể.

### Bước 1 — Domain và actor
- Viết 1 trang: domain, actor (role nghiệp vụ, ví dụ `CUSTOMER`/`ORGANIZER`/`ADMIN`), hệ thống ngoài (payment, SMTP, thiết bị).
- Liệt kê quy trình trọng tâm thành các bước đánh số.
- Vẽ máy trạng thái cho mỗi aggregate chính (ví dụ `DRAFT → SUBMITTED → APPROVED → PUBLISHED → CLOSED`).
- **Đầu ra:** `README.md` mục Business Process.

### Bước 2 — Chia service
- Mỗi service sở hữu một nhóm bảng và một máy trạng thái. Nếu hai thứ luôn đổi cùng transaction, chúng thuộc cùng service.
- Ghi bảng "service → sở hữu bảng nào → endpoint nào → gọi ai → phát/nhận topic nào".
- **Đầu ra:** `services.md`.

### Bước 3 — Decision log
- Tạo `docs/project-clarifications.md`, mỗi quyết định một mã `C01`, `C02`… gồm: câu hỏi, phương án, lựa chọn, ngày chốt, ai chốt, ảnh hưởng.
- Code và comment tham chiếu mã quyết định (`// C14: Idempotency-Key ...`) để người đọc lần ra lý do.
- **Đầu ra:** decision log có ít nhất các câu hỏi về danh tính, tiền, thời gian, hoàn tiền, cổng thanh toán.

### Bước 4 — Hợp đồng
- `docs/api/<service>-openapi.yaml` (OpenAPI 3.0.3) cho từng service.
- `docs/kafka/events.md`: envelope, topic, key, payload, ai phát, ai nhận, khi nào phát.
- `docs/database/<service>/init.sql` + ERD + `fields.md`.
- `docs/plans/00-cross-service-contracts.md`: quy ước dùng chung (ID, lỗi, auth, header).
- **Đầu ra:** hợp đồng được review trước khi code.

### Bước 5 — Khung repository
- POM gốc multi-module + Maven Wrapper (mục 9.1).
- Mỗi service một module với cấu trúc package chuẩn (mục 8).
- `docker-compose.yml`, `docker-compose.local.yml`, `.env.sample`, `infrastructure/` (mục 19).
- Realm Keycloak export sẵn: role, client từng service, audience mapper, user demo (mục 12).
- **Đầu ra:** `docker compose up -d --build` chạy được toàn bộ khung rỗng.

### Bước 6 — Lớp nền của mỗi service
Theo thứ tự: `common` (Actor, BusinessRole, ErrorCode, ErrorResponse, enum) → `exception` (BusinessException, GlobalExceptionHandler) → `config/SecurityConfig` + converter → `V1__init.sql` → entity → repository.

### Bước 7 — Tính năng theo lát dọc
Mỗi tính năng: migration → entity → repository/CAS → DTO → mapper → service interface + impl → controller → client/messaging → route + quyền ở Gateway → frontend endpoint + hook + UI → cập nhật OpenAPI/Kafka doc.

### Bước 8 — Kiểm chứng
Build, chạy thử luồng thật qua Gateway, kiểm tra DB/Kafka/email; với luồng tiền/kho: chạy song song, crash giữa chừng, gửi lặp (mục 23).

---

## 6. Cấu trúc repository

Monorepo, một POM gốc gom các module Java; frontend và service Python nằm cạnh.

```text
myapp/
├── pom.xml                         # parent: Spring Boot parent, <modules>, pluginManagement (Lombok/MapStruct)
├── mvnw, mvnw.cmd, .mvn/           # Maven Wrapper dùng chung
├── api-gateway/
├── auth-service/
├── <domain>-service/               # mỗi service: pom.xml, Dockerfile, src/main/java, src/main/resources
├── notification-service/
├── analytics-service/
├── <python>-service/               # app/, migrations/, requirements.txt, Dockerfile
├── front-end/                      # Next.js
├── infrastructure/
│   ├── kafka/init-topics.sh        # tạo topic idempotent
│   ├── keycloak/<realm>-realm.json # realm import + script phụ
│   └── mysql/seed/                 # dữ liệu mẫu nạp sau migration
├── docs/
│   ├── api/                        # OpenAPI từng service
│   ├── architecture/               # kiến trúc, luồng, thiết kế phục hồi
│   ├── database/<service>/         # init.sql, erd.md, erd.svg, fields.md
│   ├── kafka/                      # events.md, flows.md, samples/*.json
│   ├── plans/                      # kế hoạch từng service + cross-service contracts
│   ├── local-development.md
│   └── project-clarifications.md   # decision log Cxx
├── docker-compose.yml              # toàn bộ stack
├── docker-compose.infra.yml        # chỉ hạ tầng (biến thể)
├── docker-compose.local.yml        # hạ tầng cho dev chạy service bằng IDE
├── .env.sample                     # mẫu biến, commit; .env thật không commit
├── .dockerignore, .gitignore, .gitattributes
├── README.md                       # tổng quan + getting started
├── SKILL.md                        # quy ước kiến trúc/code (cho người và AI agent)
├── code-templates.md               # mẫu code
├── services.md                     # danh mục service + endpoint + mục đích
├── WORKFLOW.md                     # quy trình sửa/kiểm tra/chia sẻ
└── Docker.md                       # hướng dẫn Docker chi tiết
```

Cổng chuẩn (host → container luôn 8080):

| Thành phần | Cổng host |
|---|---|
| Frontend | 3000 |
| API Gateway | 8080 |
| Service 1..N | 8081, 8082, … (theo thứ tự cố định) |
| Keycloak | 8180 |
| Kafka (host) / (Docker) | 29092 / `kafka:9092` |
| Kafka UI | 8089 |
| Mailpit SMTP / Web | 1025 / 8025 |
| MySQL từng service | 33101, 33102, … |

---

## 7. Ranh giới service và cách giao tiếp

### 7.1. Ba loại đường dẫn

| Tiền tố | Ai gọi | Qua Gateway? | Xác thực |
|---|---|---|---|
| `/api/v1/**` | Client | Có | JWT người dùng (hoặc public cho GET danh mục) |
| `/api/v1/admin/**` | Client role ADMIN | Có | JWT + `hasRole('ADMIN')` |
| `/internal/**` | Service khác | **Không bao giờ** | Token `client_credentials` của service gọi, role `SVC_<TÊN>` |
| `/ws/<name>` | Client | Có, route WebSocket riêng | Handshake public, JWT gửi trong frame STOMP CONNECT |
| Webhook provider (vd `/api/v1/payments/<provider>/ipn`) | Provider | Có, `permitAll` | Chữ ký HMAC của provider, kiểm ở service |

### 7.2. Chọn REST hay Kafka

| Tình huống | Chọn | Ví dụ EventHub |
|---|---|---|
| Cần kết quả ngay để trả lời người dùng | REST nội bộ đồng bộ | Order → Ticket `reserve`, `confirm`, `release`, `cancel-by-order` |
| Kiểm tra quyền/thông tin ở service khác | REST nội bộ | Analytics → Event kiểm tra organizer sở hữu sự kiện |
| Phản ứng phụ, nhiều bên nghe | Kafka qua outbox | `ticket.issued` → Notification gửi email QR |
| Cập nhật read model/báo cáo | Kafka | `order.paid` → Analytics cộng doanh số |
| Đẩy realtime tới trình duyệt | WebSocket STOMP sau commit | Analytics push dashboard |

Không dùng Kafka cho bước cần trả lời ngay (EventHub từng thiết kế giữ chỗ qua Kafka ở C11 rồi thay bằng REST ở C12).

### 7.3. Quy tắc gọi giữa service
- Interface/Client riêng cho mỗi service đích (`TicketClient`, `EventClient`), DTO nội bộ khai báo trong client, `@JsonIgnoreProperties(ignoreUnknown = true)`.
- Timeout rõ ràng: connect 2s, read 5–10s.
- Lỗi nghiệp vụ của service đích (4xx có `code`) được dịch sang `ErrorCode` tương ứng; danh sách code được chuyển nguyên phải liệt kê tường minh.
- Timeout/5xx/không kết nối được → lỗi tạm thời `<TARGET>_SERVICE_UNAVAILABLE` (503), **không** diễn giải thành "không còn hàng".
- Chỉ retry khi API đích idempotent theo khóa nghiệp vụ (ví dụ `reserve` theo `orderId` sinh trước khi gọi).
- Không gọi HTTP khi đang giữ transaction/lock DB.

---

## 8. Backend: cấu trúc package và phân lớp

### 8.1. Cây package chuẩn

```text
com.myapp.<service>/
├── <Service>Application.java     # @SpringBootApplication, @EnableScheduling nếu có job
├── common/                       # enum, Actor, ServiceCaller, BusinessRole, ErrorCode, ErrorResponse, util thuần
├── config/                       # SecurityConfig, *AuthenticationConverter, KafkaConfig, WebSocketConfig, *Properties
├── controller/                   # REST controller: public, admin, internal tách file
├── dto/
│   ├── request/                  # <Tên>Request + DTO con của request
│   └── response/                 # <Tên>Response + DTO con của response
├── entity/                       # CHỈ entity và @MappedSuperclass (BaseEntity)
├── exception/                    # BusinessException, GlobalExceptionHandler, exception đặc thù
├── mapper/                       # MapStruct mapper (nếu dùng)
├── repository/                   # Spring Data JPA, query/CAS/lock; *Queries + *QueriesImpl cho SQL phức tạp
├── service/                      # interface <Tên>Service, scheduler, OutboxWriter/Publisher, bean phụ trợ
│   └── impl/                     # <Tên>ServiceImpl: nghiệp vụ + @Transactional
├── client/                       # client REST tới service khác, ServiceTokenProvider, DTO của client
├── messaging/                    # consumer, EventDecoder, exception của messaging
│   └── event/                    # record payload Kafka + interface BusinessEvent
└── websocket/                    # interceptor, session registry (nếu có WS)
```

Quy tắc cứng:
- `entity` chỉ chứa entity/mapped superclass. **Enum đặt trong `common`**, không trong `entity/enums`.
- Mỗi service giữ bản riêng của `Actor`, `BusinessRole`, `ErrorCode`, `ErrorResponse`, `BaseEntity`. **Không** tạo module "common-lib" dùng chung giữa service; không import class của service khác.
- Mỗi public record một file, package khớp thư mục.

### 8.2. Luồng phụ thuộc

```text
Controller ──► Service (interface) ──► ServiceImpl ──► Repository ──► Entity
                                          │
                                          ├──► Client (REST nội bộ)
                                          ├──► OutboxWriter (cùng transaction)
                                          └──► ApplicationEventPublisher (AFTER_COMMIT)
Consumer ──► EventDecoder ──► Service (interface)
Scheduler ──► Service / Repository (từng phần tử một transaction)
```

| Lớp | Được làm | Không được làm |
|---|---|---|
| Controller | Nhận `@Valid` DTO, lấy `@AuthenticationPrincipal Actor`, chọn HTTP status, gọi service interface | Gọi repository, trả entity, chứa nghiệp vụ, `@Transactional` |
| Service interface | Khai báo nghiệp vụ, nhận Actor/DTO/Pageable, trả DTO/Page<DTO> | — |
| ServiceImpl | Kiểm tra role + sở hữu + trạng thái, transaction, gọi repository/client/outbox | Đọc userId từ request, giữ transaction khi gọi HTTP/SMTP lâu |
| Repository | Query, khóa, CAS update | Kiểm tra quyền |
| Mapper | Chuyển Entity ↔ DTO | Kiểm tra quyền, gọi service khác |
| Consumer | Decode + validate + chuyển vào service | Chứa nghiệp vụ, nuốt lỗi |

---

## 9. Backend: code template từng lớp

### 9.1. POM gốc

```xml
<project>
    <modelVersion>4.0.0</modelVersion>
    <parent>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-parent</artifactId>
        <version>3.5.16</version>
        <relativePath/>
    </parent>
    <groupId>com.myapp</groupId>
    <artifactId>myapp</artifactId>
    <version>0.0.1-SNAPSHOT</version>
    <packaging>pom</packaging>

    <properties>
        <java.version>21</java.version>
        <!-- Bắt buộc có version trong annotationProcessorPaths, thiếu thì MapStruct sinh class sai. -->
        <lombok.version>1.18.46</lombok.version>
        <lombok-mapstruct-binding.version>0.2.0</lombok-mapstruct-binding.version>
        <mapstruct.version>1.6.3</mapstruct.version>
    </properties>

    <modules>
        <module>auth-service</module>
        <module>order-service</module>
        <!-- ... -->
        <module>api-gateway</module>
    </modules>

    <build>
        <pluginManagement>
            <plugins>
                <plugin>
                    <groupId>org.apache.maven.plugins</groupId>
                    <artifactId>maven-compiler-plugin</artifactId>
                    <configuration>
                        <!-- Thứ tự: Lombok -> binding -> MapStruct. -->
                        <annotationProcessorPaths>
                            <path><groupId>org.projectlombok</groupId><artifactId>lombok</artifactId><version>${lombok.version}</version></path>
                            <path><groupId>org.projectlombok</groupId><artifactId>lombok-mapstruct-binding</artifactId><version>${lombok-mapstruct-binding.version}</version></path>
                            <path><groupId>org.mapstruct</groupId><artifactId>mapstruct-processor</artifactId><version>${mapstruct.version}</version></path>
                        </annotationProcessorPaths>
                    </configuration>
                </plugin>
                <plugin>
                    <groupId>org.springframework.boot</groupId>
                    <artifactId>spring-boot-maven-plugin</artifactId>
                    <configuration>
                        <excludes>
                            <exclude><groupId>org.projectlombok</groupId><artifactId>lombok</artifactId></exclude>
                        </excludes>
                    </configuration>
                </plugin>
            </plugins>
        </pluginManagement>
    </build>
</project>
```

### 9.2. POM của một service

```xml
<project>
    <modelVersion>4.0.0</modelVersion>
    <parent>
        <groupId>com.myapp</groupId>
        <artifactId>myapp</artifactId>
        <version>0.0.1-SNAPSHOT</version>
        <relativePath>../pom.xml</relativePath>
    </parent>
    <artifactId>order-service</artifactId>

    <dependencies>
        <dependency><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-web</artifactId></dependency>
        <dependency><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-validation</artifactId></dependency>
        <dependency><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-security</artifactId></dependency>
        <dependency><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-oauth2-resource-server</artifactId></dependency>
        <dependency><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-data-jpa</artifactId></dependency>
        <dependency><groupId>com.mysql</groupId><artifactId>mysql-connector-j</artifactId><scope>runtime</scope></dependency>
        <dependency><groupId>org.flywaydb</groupId><artifactId>flyway-core</artifactId></dependency>
        <dependency><groupId>org.flywaydb</groupId><artifactId>flyway-mysql</artifactId></dependency>
        <!-- Chỉ thêm khi service phát/nhận Kafka -->
        <dependency><groupId>org.springframework.kafka</groupId><artifactId>spring-kafka</artifactId></dependency>
        <dependency><groupId>org.projectlombok</groupId><artifactId>lombok</artifactId><optional>true</optional></dependency>
        <!-- Chỉ thêm khi dùng MapStruct -->
        <dependency><groupId>org.mapstruct</groupId><artifactId>mapstruct</artifactId><version>${mapstruct.version}</version></dependency>
        <dependency><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-test</artifactId><scope>test</scope></dependency>
    </dependencies>

    <build>
        <plugins>
            <plugin><groupId>org.springframework.boot</groupId><artifactId>spring-boot-maven-plugin</artifactId></plugin>
        </plugins>
    </build>
</project>
```

Gateway thay `starter-web` + JPA bằng `spring-cloud-starter-gateway-server-webflux` + `starter-actuator`, import BOM `spring-cloud-dependencies` trong `dependencyManagement`.

### 9.3. Application class

```java
package com.myapp.order;

@SpringBootApplication
@EnableScheduling                                   // khi có OutboxPublisher / scheduler
@EnableConfigurationProperties(PaymentProperties.class)
public class OrderServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(OrderServiceApplication.class, args);
    }
}
```

### 9.4. `application.yml` chuẩn

Mọi giá trị môi trường đọc từ biến có mặc định chạy được ở local (IDE), Docker Compose truyền giá trị riêng.

```yaml
spring:
  application:
    name: order-service
  config:
    # Chạy từ IDE: đọc thêm .env ở gốc repo nếu có (không commit). Docker không có file này.
    import:
      - "optional:file:.env[.properties]"
      - "optional:file:../.env[.properties]"
  datasource:
    url: "${DB_URL:jdbc:mysql://${DB_HOST:localhost}:${DB_PORT:3306}/${DB_NAME:myapp_order}?serverTimezone=UTC&forceConnectionTimeZoneToSession=true&createDatabaseIfNotExist=true}"
    username: "${DB_USERNAME:root}"
    password: "${DB_PASSWORD:root}"
  jpa:
    hibernate:
      ddl-auto: validate          # schema do Flyway tạo; Hibernate chỉ kiểm khớp
    open-in-view: false           # bắt buộc: DTO map xong trong transaction
    properties:
      hibernate.jdbc.time_zone: UTC
      hibernate.type.preferred_uuid_jdbc_type: CHAR
  flyway:
    enabled: ${SPRING_FLYWAY_ENABLED:true}
  data:
    web:
      pageable:
        default-page-size: 20
        max-page-size: 100
        serialization-mode: via-dto   # Page JSON = {content, page{size,number,totalElements,totalPages}}
  kafka:
    bootstrap-servers: ${SPRING_KAFKA_BOOTSTRAP_SERVERS:localhost:29092}
    producer:
      key-serializer: org.apache.kafka.common.serialization.StringSerializer
      value-serializer: org.apache.kafka.common.serialization.StringSerializer
      acks: all
      properties:
        max.block.ms: 5000
        delivery.timeout.ms: 15000
        request.timeout.ms: 10000

logging:
  level:
    # Kafka chưa chạy thì không spam log kết nối lại mỗi giây.
    org.apache.kafka.clients.NetworkClient: ERROR
    org.springframework.kafka.support.LoggingProducerListener: "OFF"

server:
  port: "${SERVER_PORT:8084}"

myapp:
  security:
    issuer: ${KEYCLOAK_ISSUER:http://localhost:8180/realms/myapp}
    jwk-set-uri: ${KEYCLOAK_JWK_SET_URI:http://localhost:8180/realms/myapp/protocol/openid-connect/certs}
    audience: ${MYAPP_JWT_AUDIENCE:myapp-api}       # để trống thì bỏ kiểm audience
    role-claim: ${MYAPP_ROLE_CLAIM:realm_access.roles}
  s2s:
    token-uri: ${KEYCLOAK_SERVICE_TOKEN_URI:http://localhost:8180/realms/myapp/protocol/openid-connect/token}
    client-id: ${ORDER_SERVICE_CLIENT_ID:myapp-order-service}
    client-secret: ${ORDER_SERVICE_CLIENT_SECRET:myapp-order-service-dev-secret}
  ticket-service:
    base-url: ${TICKET_SERVICE_URL:http://localhost:8083}
  order:
    payment-ttl: PT10M
    expiry-delay-ms: 10000
    outbox-delay-ms: 1000
```

Consumer thêm:

```yaml
spring:
  kafka:
    consumer:
      group-id: notification-service     # mỗi service một group
      auto-offset-reset: earliest
      enable-auto-commit: false          # container commit sau khi xử lý/recover
      max-poll-records: 1
      key-deserializer: org.apache.kafka.common.serialization.StringDeserializer
      value-deserializer: org.apache.kafka.common.serialization.StringDeserializer
    listener:
      ack-mode: record
      concurrency: 3                     # = số partition
      missing-topics-fatal: true         # topic do kafka-init tạo, thiếu là lỗi cấu hình
```

### 9.5. `common/` — principal, role, lỗi

```java
// common/BusinessRole.java — role nghiệp vụ, ánh xạ từ realm role. Mỗi tài khoản đúng một role.
public enum BusinessRole { CUSTOMER, ORGANIZER, ADMIN }

// common/Actor.java — người dùng đã xác thực, tạo từ JWT. Không bao giờ nhận từ body/header.
public record Actor(UUID userId, BusinessRole role, String email) {}

// common/ServiceCaller.java — service nội bộ gọi bằng client_credentials; clientId = claim azp.
public record ServiceCaller(String clientId) {}

// common/ErrorCode.java — mã lỗi ổn định kèm HTTP status. Comment ghi mã quyết định liên quan.
public enum ErrorCode {
    VALIDATION_ERROR(400),
    EMAIL_NOT_VERIFIED(403),
    ORDER_NOT_FOUND(404),
    ORDER_NOT_PAYABLE(409),
    IDEMPOTENCY_KEY_REUSED(409),   // cùng key, nội dung khác
    CONCURRENT_UPDATE(409),        // lock timeout/deadlock, an toàn để thử lại
    REFUND_WINDOW_EXPIRED(422),
    INTERNAL_ERROR(500),
    TICKET_SERVICE_UNAVAILABLE(503);

    private final int httpStatus;
    ErrorCode(int httpStatus) { this.httpStatus = httpStatus; }
    public int httpStatus() { return httpStatus; }
}

// common/ErrorResponse.java — format lỗi thống nhất toàn hệ thống.
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ErrorResponse(String code, String message, Instant timestamp, String path,
                            List<UUID> takenSeatIds /* trường phụ tùy code, null thì không xuất */) {
    public ErrorResponse(String code, String message, Instant timestamp, String path) {
        this(code, message, timestamp, path, null);
    }
}
```

Quy ước status: 400 validation, 401 chưa xác thực, 403 không có quyền/không sở hữu, 404 không tồn tại (hoặc không được thấy), 409 xung đột trạng thái/trùng, 422 vi phạm quy tắc nghiệp vụ theo thời gian/điều kiện, 503 phụ thuộc tạm thời không sẵn sàng.

### 9.6. `exception/`

```java
// exception/BusinessException.java
public class BusinessException extends RuntimeException {
    private final ErrorCode errorCode;
    public BusinessException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }
    public ErrorCode getErrorCode() { return errorCode; }
}
```

```java
// exception/GlobalExceptionHandler.java
@RestControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ErrorResponse> handleBusiness(BusinessException error, HttpServletRequest request) {
        return respond(error.getErrorCode(), error.getMessage(), request);
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class,
            MethodArgumentTypeMismatchException.class, MissingServletRequestParameterException.class,
            HandlerMethodValidationException.class, MissingRequestHeaderException.class})
    public ResponseEntity<ErrorResponse> handleValidation(Exception error, HttpServletRequest request) {
        String message = "Invalid request";
        if (error instanceof MethodArgumentNotValidException invalid && invalid.getBindingResult().getFieldError() != null) {
            var field = invalid.getBindingResult().getFieldError();
            message = field.getField() + ": " + field.getDefaultMessage();
        } else if (error instanceof MethodArgumentTypeMismatchException mismatch) {
            message = mismatch.getName() + ": invalid value";
        } else if (error instanceof MissingServletRequestParameterException missing) {
            message = missing.getParameterName() + ": is required";
        } else if (error instanceof MissingRequestHeaderException missingHeader) {
            message = missingHeader.getHeaderName() + " header is required";
        }
        return respond(ErrorCode.VALIDATION_ERROR, message, request);
    }

    /** Lock wait timeout/deadlock: transaction đã rollback, client thử lại an toàn. */
    @ExceptionHandler({CannotAcquireLockException.class, PessimisticLockingFailureException.class})
    public ResponseEntity<ErrorResponse> handleLock(Exception error, HttpServletRequest request) {
        log.warn("Lock conflict on {}: {}", request.getRequestURI(), error.getClass().getSimpleName());
        return respond(ErrorCode.CONCURRENT_UPDATE, "Concurrent update, please retry", request);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ErrorResponse> handleNotFound(NoResourceFoundException e, HttpServletRequest request) {
        return ResponseEntity.status(404).body(new ErrorResponse("NOT_FOUND", "Resource not found", Instant.now(), request.getRequestURI()));
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ErrorResponse> handleMethod(HttpRequestMethodNotSupportedException e, HttpServletRequest request) {
        return ResponseEntity.status(405).body(new ErrorResponse("METHOD_NOT_ALLOWED", "Method not allowed", Instant.now(), request.getRequestURI()));
    }

    /** Lỗi không lường trước: chi tiết chỉ vào log, response không lộ exception. */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleUnexpected(Exception error, HttpServletRequest request) {
        log.error("Unexpected error on {}", request.getRequestURI(), error);
        return respond(ErrorCode.INTERNAL_ERROR, "Unexpected error", request);
    }

    private static ResponseEntity<ErrorResponse> respond(ErrorCode code, String message, HttpServletRequest request) {
        return ResponseEntity.status(code.httpStatus())
                .body(new ErrorResponse(code.name(), message, Instant.now(), request.getRequestURI()));
    }
}
```

### 9.7. `config/SecurityConfig` của service nghiệp vụ

```java
@Configuration
public class SecurityConfig {

    @Bean
    Clock clock() { return Clock.systemUTC(); }      // inject Clock thay vì Instant.now() để kiểm thử được

    /** RS256, issuer, audience (nếu cấu hình), exp/nbf mặc định. */
    @Bean
    JwtDecoder jwtDecoder(@Value("${myapp.security.issuer}") String issuer,
                          @Value("${myapp.security.jwk-set-uri}") String jwkSetUri,
                          @Value("${myapp.security.audience:}") String audience) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(jwkSetUri)
                .jwsAlgorithm(SignatureAlgorithm.RS256).build();
        OAuth2TokenValidator<Jwt> validator = JwtValidators.createDefaultWithIssuer(issuer);
        if (!audience.isBlank()) {
            OAuth2TokenValidator<Jwt> audienceValidator = jwt -> jwt.getAudience() != null
                    && jwt.getAudience().contains(audience)
                    ? OAuth2TokenValidatorResult.success()
                    : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Invalid audience", null));
            validator = new DelegatingOAuth2TokenValidator<>(validator, audienceValidator);
        }
        decoder.setJwtValidator(validator);
        return decoder;
    }

    @Bean
    CallerAuthenticationConverter callerAuthenticationConverter(
            @Value("${myapp.security.role-claim}") String roleClaim) {
        // azp của client service → role kỹ thuật. Mỗi service gọi vào một role riêng.
        return new CallerAuthenticationConverter(roleClaim, Map.of(
                "myapp-order-service", "SVC_ORDER",
                "myapp-analytics-service", "SVC_ANALYTICS"));
    }

    @Bean
    AuthenticationEntryPoint authenticationEntryPoint(ObjectMapper mapper) {
        return (request, response, error) -> {
            response.setStatus(401);
            response.setHeader("WWW-Authenticate", "Bearer");
            response.setContentType("application/json");
            mapper.writeValue(response.getOutputStream(),
                    new ErrorResponse("UNAUTHORIZED", "Authentication required", Instant.now(), request.getRequestURI()));
        };
    }

    @Bean
    AccessDeniedHandler accessDeniedHandler(ObjectMapper mapper) {
        return (request, response, error) -> {
            response.setStatus(403);
            response.setContentType("application/json");
            mapper.writeValue(response.getOutputStream(),
                    new ErrorResponse("FORBIDDEN", "Access denied", Instant.now(), request.getRequestURI()));
        };
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, JwtDecoder decoder,
                                            CallerAuthenticationConverter converter,
                                            AuthenticationEntryPoint entryPoint,
                                            AccessDeniedHandler deniedHandler) throws Exception {
        return http.csrf(csrf -> csrf.disable())              // chỉ nhận Bearer header
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(cache -> cache.disable())
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/error").permitAll()
                        // public
                        .requestMatchers(HttpMethod.GET, "/api/v1/products", "/api/v1/products/*").permitAll()
                        // người dùng theo method + path
                        .requestMatchers(HttpMethod.POST, "/api/v1/orders").hasRole("CUSTOMER")
                        .requestMatchers(HttpMethod.GET, "/api/v1/orders/me", "/api/v1/orders/*").hasRole("CUSTOMER")
                        .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                        // nội bộ: đúng service mới vào đúng nhóm endpoint
                        .requestMatchers(HttpMethod.POST, "/internal/reservations", "/internal/reservations/*/confirm")
                        .hasRole("SVC_ORDER")
                        .anyRequest().denyAll())                        // P5
                .exceptionHandling(e -> e.authenticationEntryPoint(entryPoint).accessDeniedHandler(deniedHandler))
                .oauth2ResourceServer(rs -> rs
                        .jwt(jwt -> jwt.decoder(decoder).jwtAuthenticationConverter(converter))
                        .authenticationEntryPoint(entryPoint).accessDeniedHandler(deniedHandler))
                .build();
    }
}
```

### 9.8. `config/CallerAuthenticationConverter` — JWT → Actor / ServiceCaller

Service không có API nội bộ dùng bản rút gọn `ActorAuthenticationConverter` (bỏ nhánh `azp`).

```java
/**
 * JWT đã xác minh → principal.
 * - Token client_credentials của service trong danh sách (claim azp) → ServiceCaller, ROLE_SVC_*.
 * - Token người dùng → Actor với đúng một business role, ROLE_<role>.
 * Fail closed: thiếu exp, sub không phải UUID, 0 hoặc >1 business role → invalid_token.
 */
public class CallerAuthenticationConverter implements Converter<Jwt, AbstractAuthenticationToken> {
    private static final String UUID_PATTERN = "[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}";
    private final String roleClaim;
    private final Map<String, String> internalClients;

    public CallerAuthenticationConverter(String roleClaim, Map<String, String> internalClients) {
        this.roleClaim = roleClaim;
        this.internalClients = Map.copyOf(internalClients);
    }

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        if (jwt.getExpiresAt() == null) throw invalid();
        String clientId = jwt.getClaimAsString("azp");
        if (clientId != null && internalClients.containsKey(clientId)) {
            return UsernamePasswordAuthenticationToken.authenticated(new ServiceCaller(clientId), null,
                    List.of(new SimpleGrantedAuthority("ROLE_" + internalClients.get(clientId))));
        }
        Set<BusinessRole> roles = businessRoles(jwt);
        if (roles.size() != 1 || jwt.getSubject() == null || !jwt.getSubject().matches(UUID_PATTERN)) {
            throw invalid();
        }
        BusinessRole role = roles.iterator().next();
        // email chỉ tin khi email_verified = true
        String email = Boolean.TRUE.equals(jwt.getClaimAsBoolean("email_verified")) ? jwt.getClaimAsString("email") : null;
        return UsernamePasswordAuthenticationToken.authenticated(
                new Actor(UUID.fromString(jwt.getSubject()), role, email), null,
                List.of(new SimpleGrantedAuthority("ROLE_" + role.name())));
    }

    /** Đọc claim lồng nhau theo đường dẫn chấm, ví dụ realm_access.roles; bỏ qua role kỹ thuật của IdP. */
    private Set<BusinessRole> businessRoles(Jwt jwt) {
        Object value = jwt.getClaims();
        for (String component : roleClaim.split("\\.")) {
            value = value instanceof Map<?, ?> map ? map.get(component) : null;
        }
        Collection<?> values = value instanceof Collection<?> c ? c : value instanceof String s ? List.of(s) : List.of();
        Set<BusinessRole> roles = new HashSet<>();
        for (Object candidate : values) {
            if (candidate instanceof String name) {
                try { roles.add(BusinessRole.valueOf(name)); } catch (IllegalArgumentException ignored) { }
            }
        }
        return roles;
    }

    private static OAuth2AuthenticationException invalid() { return new OAuth2AuthenticationException("invalid_token"); }
}
```

### 9.9. `entity/` — BaseEntity và entity

```java
// entity/BaseEntity.java — audit thời gian bằng Hibernate, UTC Instant.
@Getter @Setter
@MappedSuperclass
public abstract class BaseEntity {
    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
```

Khi cần `created_by/updated_by`, dùng Spring Data Auditing (`@EnableJpaAuditing`, `AuditorAware` lấy `Actor.userId()` từ SecurityContext). Worker/consumer không có SecurityContext nên actor sẽ rỗng; cần thì cấp danh tính hệ thống riêng. Chỉ thêm cột vào entity khi migration đã có cột đó.

```java
// entity/Order.java
@Entity
@Table(name = "orders", indexes = {
        @Index(name = "idx_order_customer", columnList = "customer_id, created_at"),
        @Index(name = "idx_order_expiry", columnList = "status, expires_at")
})
@Getter @Setter @NoArgsConstructor
public class Order extends BaseEntity {

    /** ID sinh ở service trước khi gọi service khác (dùng làm khóa idempotency), nên không @GeneratedValue. */
    @Id
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, updatable = false, length = 36)
    private UUID id;

    /** UUID mềm sang IdP/service khác: không @ManyToOne. */
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "customer_id", nullable = false, length = 36)
    private UUID customerId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20)
    private OrderStatus status = OrderStatus.PENDING_PAYMENT;    // enum import từ common

    @Column(name = "total_amount", nullable = false, precision = 14, scale = 2)
    private BigDecimal totalAmount;

    @Column(nullable = false, length = 3)
    private String currency = "VND";

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    /** Quan hệ trong cùng DB service: được dùng. */
    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<OrderItem> items = new ArrayList<>();
}
```

Khi ID do DB/Hibernate sinh: `@Id @GeneratedValue(strategy = GenerationType.UUID) @JdbcTypeCode(SqlTypes.CHAR) @Column(length = 36)`.

Bảng tên trùng từ khóa JPQL (`order`): đặt tên bảng `orders`; nếu entity tên `Order` thì JPQL vẫn chạy với tên entity, nhưng cân nhắc `PurchaseOrder` để tránh nhầm.

### 9.10. Migration Flyway

`src/main/resources/db/migration/V1__init.sql`:

```sql
-- V1: schema Order. Không sửa file này sau khi đã chạy; thay đổi thêm V2__..., V3__...

CREATE TABLE orders (
  id CHAR(36) PRIMARY KEY,
  customer_id CHAR(36) NOT NULL,
  event_id CHAR(36) NOT NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'PENDING_PAYMENT',
  total_amount DECIMAL(14,2) NOT NULL,
  currency VARCHAR(3) NOT NULL DEFAULT 'VND',
  expires_at TIMESTAMP NOT NULL,
  idempotency_key VARCHAR(100) NULL,
  request_hash CHAR(64) NULL,
  created_at TIMESTAMP NOT NULL,
  updated_at TIMESTAMP NOT NULL,
  -- Ràng buộc "mỗi khách tối đa một đơn chờ thanh toán / sự kiện" bằng generated column + UNIQUE:
  pending_slot VARCHAR(73) GENERATED ALWAYS AS (
    CASE WHEN status = 'PENDING_PAYMENT' THEN CONCAT(customer_id, ':', event_id) END) STORED,
  UNIQUE KEY uk_order_idempotency (customer_id, idempotency_key),
  UNIQUE KEY uk_order_pending_slot (pending_slot),
  CHECK (status IN ('PENDING_PAYMENT','PAID','FAILED','EXPIRED','CANCELLED','REFUNDED')),
  CHECK (total_amount >= 0),
  INDEX idx_order_customer (customer_id, created_at),
  INDEX idx_order_expiry (status, expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE order_items (
  id CHAR(36) PRIMARY KEY,
  order_id CHAR(36) NOT NULL,
  ticket_type_id CHAR(36) NOT NULL,          -- UUID mềm sang service khác: KHÔNG FK
  quantity INT NOT NULL,
  unit_price DECIMAL(14,2) NOT NULL,
  line_total DECIMAL(14,2) NOT NULL,
  FOREIGN KEY (order_id) REFERENCES orders(id),   -- FK trong cùng DB: được
  UNIQUE KEY uk_order_type (order_id, ticket_type_id),
  CHECK (quantity > 0 AND unit_price >= 0 AND line_total = quantity * unit_price)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE outbox_events (
  id CHAR(36) PRIMARY KEY,                   -- = messageId
  aggregate_id CHAR(36) NOT NULL,            -- = Kafka key
  event_type VARCHAR(100) NOT NULL,          -- = topic
  payload JSON NOT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
  created_at TIMESTAMP NOT NULL,
  published_at TIMESTAMP NULL,
  INDEX idx_outbox_pending (status, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
```

Consumer có bảng dedup:

```sql
CREATE TABLE processed_events (
  id CHAR(36) PRIMARY KEY,                   -- = messageId của message nguồn
  processed_at TIMESTAMP NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
```

Quy tắc migration:
- Đặt ràng buộc nghiệp vụ ở DB (UNIQUE, CHECK, generated column) làm chốt cuối khi hai request chạy song song; code kiểm trước chỉ để báo lỗi đẹp.
- Script sửa dữ liệu cũ chạy tay để cùng thư mục nhưng **không** có tiền tố `V<n>__` (Flyway bỏ qua), ví dụ `helper_legacy_datetime.sql`.
- Chuyển service từ `ddl-auto: update` sang Flyway: DB rỗng chỉ cần V1; DB đã có bảng thì baseline có kiểm soát, không bật `baseline-on-migrate` mặc định.
- Hibernate `update` không thêm FK khi đã có index trên cột, không đổi ENUM sang VARCHAR. Không dựa vào nó ở môi trường dùng chung.

### 9.11. `repository/`

```java
public interface OrderRepository extends JpaRepository<Order, UUID> {

    /** Phân trang không fetch collection (tránh phân trang trong bộ nhớ); item nạp riêng bằng findByOrderIdIn. */
    Page<Order> findByCustomerId(UUID customerId, Pageable pageable);

    /** Kiểm tra sở hữu ngay trong query: không thấy thì 404, không lộ đơn người khác. */
    Optional<Order> findByIdAndCustomerId(UUID id, UUID customerId);

    Optional<Order> findByCustomerIdAndIdempotencyKey(UUID customerId, String idempotencyKey);

    /** Tuần tự hóa các luồng cùng sửa một đơn (webhook, expiry, cancel). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Order o where o.id = :id")
    Optional<Order> findByIdForUpdate(@Param("id") UUID id);

    /** Scheduler lấy ID theo lô, xử lý từng ID trong transaction riêng. */
    @Query("select o.id from Order o where o.status = :status and o.expiresAt <= :now order by o.expiresAt")
    List<UUID> findExpiredIds(@Param("status") OrderStatus status, @Param("now") Instant now, Pageable page);
}
```

CAS (compare-and-set) chuyển trạng thái, kiểm số dòng ở ServiceImpl:

```java
@Modifying(clearAutomatically = true, flushAutomatically = true)
@Query("update Event e set e.status = :next where e.id = :id and e.organizerId = :owner and e.status = :expected")
int changeStatus(@Param("id") UUID id, @Param("owner") UUID owner,
                 @Param("expected") EventStatus expected, @Param("next") EventStatus next);
```

Trừ kho có điều kiện (không đọc lên Java rồi cộng trừ):

```sql
UPDATE ticket_types
SET available_quantity = available_quantity - :quantity,
    reserved_quantity  = reserved_quantity  + :quantity
WHERE id = :id AND status = 'ACTIVE' AND available_quantity >= :quantity;
```

Khóa nhiều dòng: luôn theo thứ tự ID ổn định để tránh deadlock:

```java
@Lock(LockModeType.PESSIMISTIC_WRITE)
@Query("select t from TicketType t where t.id in :ids order by t.id")
List<TicketType> findAllByIdsForUpdate(@Param("ids") Collection<UUID> ids);
```

Với `open-in-view: false`, mọi query đọc entity để map DTO phải nạp sẵn quan hệ cần dùng (`@EntityGraph(attributePaths = "category")` hoặc `join fetch`), nếu không sẽ gặp `LazyInitializationException`. Method có `@Query` không nhận `@EntityGraph`, viết `join fetch`.

SQL phức tạp (UPSERT, báo cáo): tách `XxxQueries` interface + `XxxQueriesImpl` dùng `JdbcTemplate`/`NamedParameterJdbcTemplate`, repository chính `extends JpaRepository<..>, XxxQueries`.

### 9.12. `dto/` — request/response bằng record

```java
// dto/request/CreateOrderRequest.java
/** Client chỉ gửi lựa chọn; giá, tổng tiền, customerId do server quyết định. */
public record CreateOrderRequest(
        @NotNull UUID eventId,
        @NotEmpty @Size(max = 10) List<@Valid @NotNull OrderItemInput> items) {

    public record OrderItemInput(
            @NotNull UUID ticketTypeId,
            @NotNull @Min(1) Integer quantity,
            @NotEmpty List<@Valid @NotNull HolderInput> holders) {}

    public record HolderInput(
            UUID seatId,
            @NotBlank @Size(max = 100) String holderName,
            @Email @Size(max = 255) String holderEmail,
            @Size(max = 20) String holderPhone) {}
}
```

```java
// dto/response/OrderResponse.java
public record OrderResponse(UUID id, UUID eventId, OrderStatus status, BigDecimal totalAmount,
                            String currency, Instant expiresAt, List<OrderItemResponse> items) {
    /** Factory tĩnh khi map cần dữ liệu ngoài entity (item nạp riêng). */
    public static OrderResponse from(Order order, List<OrderItem> items) { /* ... */ }
}
```

Quy tắc:
- Request đặt tên `<Tên>Request`, response `<Tên>Response`; DTO con nằm cùng thư mục với DTO cha (kể cả tên không có hậu tố, như `CategoryRef`).
- Không tạo DTO bọc trang riêng; trả `Page<XxxResponse>` của Spring Data (đã cấu hình `via-dto`).
- Validation đặt ở DTO; quy tắc liên trường (startTime < endTime, holders.size == quantity) kiểm ở ServiceImpl.
- Response không bao giờ là entity.

### 9.13. `mapper/`

MapStruct cho map đơn giản:

```java
@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
public interface EventMapper {
    EventResponse toResponse(Event event);
    CategoryRef toRef(Category category);

    /** Patch: chỉ ghi trường không null. */
    @BeanMapping(nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE)
    void updateEntity(UpdateEventRequest request, @MappingTarget Event event);
}
```

Map phức tạp (ghép dữ liệu nhiều nguồn) dùng factory tĩnh `Response.from(...)` hoặc method private trong ServiceImpl. Chọn một kiểu cho mỗi service và giữ nhất quán. Mapper không kiểm tra quyền.

### 9.14. `service/` — interface và impl

```java
// service/OrderService.java
public interface OrderService {
    record CreateResult(OrderResponse order, boolean created) {}

    CreateResult create(Actor customer, CreateOrderRequest request, String idempotencyKey);
    Page<OrderResponse> getMine(Actor customer, Pageable pageable);
    OrderResponse getDetail(Actor customer, UUID orderId);
    OrderResponse cancel(Actor customer, UUID orderId);
}
```

```java
// service/impl/OrderServiceImpl.java (rút gọn luồng tạo đơn có gọi service khác)
@Service
public class OrderServiceImpl implements OrderService {
    private final OrderRepository orders;
    private final TicketClient ticketClient;
    private final TransactionTemplate tx;     // transaction thủ công quanh phần ghi DB
    private final Clock clock;

    // constructor injection, không @Autowired field

    @Override
    public CreateResult create(Actor customer, CreateOrderRequest request, String idempotencyKey) {
        String key = normalizeKey(idempotencyKey);
        String hash = key == null ? null : requestHash(request);          // SHA-256 của request chuẩn hóa
        if (key != null) {
            Optional<CreateResult> replay = replay(customer, key, hash);  // cùng key + cùng hash → trả đơn cũ (200)
            if (replay.isPresent()) return replay.get();                  // cùng key + khác hash → 409
        }
        ensureNoPendingOrder(customer, request.eventId());                // kiểm trước, UNIQUE là chốt cuối

        UUID orderId = UUID.randomUUID();                                 // sinh trước để reserve idempotent
        var reservation = ticketClient.reserve(orderId, request.eventId(), toItems(request),
                clock.instant().plus(paymentTtl));                        // HTTP NGOÀI transaction
        try {
            Order saved = tx.execute(status -> orders.saveAndFlush(buildOrder(orderId, customer, request, reservation, key, hash)));
            return new CreateResult(OrderResponse.from(saved, saved.getItems()), true);
        } catch (RuntimeException error) {
            ticketClient.releaseQuietly(reservation.reservationId());     // bù trừ
            if (error instanceof DataIntegrityViolationException && key != null) {
                // Thua UNIQUE do request song song cùng key: trả kết quả của request thắng.
                Optional<CreateResult> replay = replay(customer, key, hash);
                if (replay.isPresent()) return replay.get();
            }
            throw error;
        }
    }
}
```

Quy tắc transaction:
- `@Transactional` đặt ở method public của ServiceImpl; đọc dùng `@Transactional(readOnly = true)`.
- Gọi HTTP/SMTP/provider **ngoài** transaction. Khi một method vừa gọi HTTP vừa ghi DB, dùng `TransactionTemplate` bọc riêng phần ghi.
- Gọi `this.method()` không đi qua proxy Spring, transaction không mở. Cần transaction riêng (`REQUIRES_NEW`) thì tách sang bean khác.
- Bean ghi outbox dùng `Propagation.MANDATORY` để bắt buộc chạy trong transaction nghiệp vụ.
- Sau commit mới làm việc phụ (push WebSocket, gọi release) bằng `@TransactionalEventListener(phase = AFTER_COMMIT)` hoặc gọi sau khi `tx.execute` trả về.

### 9.15. `controller/`

```java
/**
 * Đơn hàng của CUSTOMER đang đăng nhập; customerId lấy từ JWT.
 */
@RestController
@RequestMapping("/api/v1/orders")
public class OrderController {
    private final OrderService orderService;

    public OrderController(OrderService orderService) { this.orderService = orderService; }

    /**
     * POST /api/v1/orders
     * Mục đích: Tạo đơn và giữ chỗ trong 10 phút.
     * Header Idempotency-Key tùy chọn: gửi lại cùng key + cùng nội dung trả 200 với đơn cũ; khác nội dung trả 409.
     * Trả 201 khi tạo mới.
     */
    @PostMapping
    public ResponseEntity<OrderResponse> create(@AuthenticationPrincipal Actor actor,
                                                @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                                @Valid @RequestBody CreateOrderRequest request) {
        var result = orderService.create(actor, request, idempotencyKey);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.order());
    }

    /**
     * GET /api/v1/orders/me?page=&size=&sort=
     * Mục đích: Danh sách đơn của tôi, mới nhất trước. Mặc định createdAt,desc rồi id,desc; size tối đa 100.
     */
    @GetMapping("/me")
    public Page<OrderResponse> getMine(@AuthenticationPrincipal Actor actor,
                                       @PageableDefault(size = 20)
                                       @SortDefault.SortDefaults({
                                               @SortDefault(sort = "createdAt", direction = Sort.Direction.DESC),
                                               @SortDefault(sort = "id", direction = Sort.Direction.DESC)})
                                       Pageable pageable) {
        return orderService.getMine(actor, pageable);
    }

    /** POST /api/v1/orders/{id}/cancel — Mục đích: Hủy đơn chưa thanh toán để trả chỗ ngay. */
    @PostMapping("/{id}/cancel")
    public OrderResponse cancel(@AuthenticationPrincipal Actor actor, @PathVariable UUID id) {
        return orderService.cancel(actor, id);
    }
}
```

Quy tắc controller:
- Javadoc mỗi endpoint: HTTP method + path đầy đủ, dòng `Mục đích:`, quyền, ý nghĩa tham số, kết quả/lỗi đáng chú ý. Khớp `services.md`.
- Tách file theo đối tượng gọi: `XxxController` (public/user), `AdminXxxController` (`/api/v1/admin/...`), `InternalXxxController` (`/internal/...`).
- Path variable dạng chuỗi tự do có `@Pattern`/`@Size` và `@Validated` trên class.
- Sort cho phép phải được whitelist ở service (`Set.of("createdAt", "id", ...)`), không cho client sort theo cột tùy ý.

### 9.16. `client/` — gọi service khác bằng token S2S

```java
// client/ServiceTokenProvider.java — token client_credentials, cache tới 30 giây trước hạn.
@Component
public class ServiceTokenProvider {
    private final RestClient client;
    private final Clock clock;
    private final String tokenUri, clientId, clientSecret;
    private String accessToken;
    private Instant refreshAt = Instant.EPOCH;

    public ServiceTokenProvider(Clock clock,
                                @Value("${myapp.s2s.token-uri}") String tokenUri,
                                @Value("${myapp.s2s.client-id}") String clientId,
                                @Value("${myapp.s2s.client-secret}") String clientSecret) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(2));
        factory.setReadTimeout(Duration.ofSeconds(5));
        this.client = RestClient.builder().requestFactory(factory).build();
        this.clock = clock; this.tokenUri = tokenUri; this.clientId = clientId; this.clientSecret = clientSecret;
    }

    public synchronized String getToken() {
        if (accessToken != null && clock.instant().isBefore(refreshAt)) return accessToken;
        var form = new LinkedMultiValueMap<String, String>();
        form.add("grant_type", "client_credentials");
        form.add("client_id", clientId);
        form.add("client_secret", clientSecret);
        Map<?, ?> result = client.post().uri(tokenUri).contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form).retrieve().body(Map.class);
        if (result == null || !(result.get("access_token") instanceof String token) || token.isBlank()
                || !(result.get("expires_in") instanceof Number lifetime) || lifetime.longValue() <= 0) {
            throw new IllegalStateException("Invalid service token response");
        }
        accessToken = token;
        refreshAt = clock.instant().plusSeconds(Math.max(0, lifetime.longValue() - 30));
        return token;
    }

    /** Bên nhận trả 401 (IdP khởi động lại, đổi khóa ký) thì bỏ cache. */
    public synchronized void invalidate() { accessToken = null; refreshAt = Instant.EPOCH; }
}
```

```java
// client/TicketClient.java (rút gọn)
@Component
public class TicketClient {
    /** Code nghiệp vụ của service đích được chuyển nguyên cho client của mình. */
    private static final Set<String> PASS_THROUGH = Set.of("SEAT_TAKEN", "TICKET_TYPE_NOT_ON_SALE", "VALIDATION_ERROR");

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Reservation(UUID reservationId, UUID orderId, String status, Instant expiresAt) {}
    private record ReserveRequest(UUID orderId, UUID eventId, Instant expiresAt, List<ReserveItem> items) {}

    private final RestClient restClient;
    private final ServiceTokenProvider tokens;
    private final ObjectMapper mapper;

    public TicketClient(@Value("${myapp.ticket-service.base-url}") String baseUrl,
                        ServiceTokenProvider tokens, ObjectMapper mapper) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(2));
        factory.setReadTimeout(Duration.ofSeconds(10));
        this.restClient = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
        this.tokens = tokens; this.mapper = mapper;
    }

    /** Idempotent theo orderId nên retry một lần khi lỗi tạm thời, vẫn cùng orderId. */
    public Reservation reserve(UUID orderId, UUID eventId, List<ReserveItem> items, Instant expiresAt) {
        var body = new ReserveRequest(orderId, eventId, expiresAt, items);
        Supplier<Reservation> call = () -> withToken(token -> restClient.post().uri("/internal/reservations")
                .headers(h -> h.setBearerAuth(token))
                .contentType(MediaType.APPLICATION_JSON).body(body)
                .retrieve().body(Reservation.class));
        try {
            return call.get();
        } catch (BusinessException error) {
            if (error.getErrorCode() != ErrorCode.TICKET_SERVICE_UNAVAILABLE) throw error;
            return call.get();
        }
    }

    /** Bù trừ: lỗi chỉ log, cơ chế hết hạn bên kia sẽ tự trả chỗ. */
    public void releaseQuietly(UUID reservationId) { /* try { ... } catch (RuntimeException e) { log.warn(...) } */ }

    private <T> T withToken(Function<String, T> call) {
        try {
            try {
                return call.apply(tokens.getToken());
            } catch (HttpClientErrorException.Unauthorized error) {
                tokens.invalidate();
                return call.apply(tokens.getToken());
            }
        } catch (HttpStatusCodeException error) {
            throw translate(error);          // 4xx có code trong PASS_THROUGH → BusinessException cùng code
        } catch (RestClientException | IllegalStateException error) {
            throw new BusinessException(ErrorCode.TICKET_SERVICE_UNAVAILABLE, "Ticket service unavailable");
        }
    }
}
```

### 9.17. Outbox: ghi cùng transaction, publish sau

```java
// entity/OutboxEvent.java
@Entity
@Table(name = "outbox_events", indexes = @Index(name = "idx_outbox_pending", columnList = "status, created_at"))
@Getter @Setter @NoArgsConstructor
public class OutboxEvent {
    @Id @JdbcTypeCode(SqlTypes.CHAR) @Column(nullable = false, updatable = false, length = 36)
    private UUID id;                                   // = messageId
    @JdbcTypeCode(SqlTypes.CHAR) @Column(name = "aggregate_id", nullable = false, length = 36)
    private UUID aggregateId;                          // = Kafka key
    @Column(name = "event_type", nullable = false, length = 100)
    private String eventType;                          // = topic
    @JdbcTypeCode(SqlTypes.JSON) @Column(nullable = false, columnDefinition = "json")
    private String payload;
    @Column(nullable = false, length = 16)
    private String status = "PENDING";
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
    @Column(name = "published_at")
    private Instant publishedAt;
}
```

```java
// service/OutboxWriter.java
@Component
public class OutboxWriter {
    private final OutboxEventRepository repository;
    private final ObjectMapper mapper;

    public OutboxWriter(OutboxEventRepository repository, ObjectMapper mapper) {
        this.repository = repository; this.mapper = mapper;
    }

    /** Bắt buộc chạy trong transaction nghiệp vụ: thay đổi và message cùng commit hoặc cùng rollback. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void append(String eventType, UUID key, UUID eventId, Instant occurredAt, Map<String, Object> fields) {
        UUID messageId = UUID.randomUUID();                     // sinh MỘT lần
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("messageId", messageId);
        envelope.put("eventType", eventType);
        envelope.put("occurredAt", occurredAt);                 // thời điểm nghiệp vụ, không phải lúc publish
        envelope.put("eventId", eventId);
        envelope.putAll(fields);

        OutboxEvent event = new OutboxEvent();
        event.setId(messageId);
        event.setAggregateId(key);
        event.setEventType(eventType);
        event.setCreatedAt(occurredAt);
        try {
            event.setPayload(mapper.writeValueAsString(envelope));
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Cannot serialize outbox payload " + eventType, error);
        }
        repository.save(event);
    }
}
```

```java
// service/OutboxPublisher.java
/**
 * Đẩy outbox PENDING theo thứ tự created_at. Chỉ đánh PUBLISHED sau khi broker ACK. Lỗi thì dừng lô, thử lại sau
 * 30 giây, log một lần khi chuyển sang lỗi. Gửi lặp khi crash là an toàn vì consumer dedup theo messageId.
 */
@Component
public class OutboxPublisher {
    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);
    private static final Duration RETRY_DELAY = Duration.ofSeconds(30);
    private final OutboxEventRepository repository;
    private final KafkaTemplate<String, String> kafka;
    private final Clock clock;
    private boolean failing;
    private Instant retryAt = Instant.EPOCH;

    // constructor ...

    @Scheduled(fixedDelayString = "${myapp.order.outbox-delay-ms:1000}")
    public void publishDue() {
        if (failing && clock.instant().isBefore(retryAt)) return;
        for (OutboxEvent event : repository.findTop100ByStatusOrderByCreatedAtAsc("PENDING")) {
            try {
                kafka.send(event.getEventType(), event.getAggregateId().toString(), event.getPayload())
                        .get(15, TimeUnit.SECONDS);
            } catch (Exception error) {
                if (error instanceof InterruptedException) Thread.currentThread().interrupt();
                if (!failing) {
                    log.warn("Outbox publish failed for {} {}, will retry: {}",
                            event.getEventType(), event.getId(), error.getClass().getSimpleName());   // không log payload
                    failing = true;
                }
                retryAt = clock.instant().plus(RETRY_DELAY);
                return;
            }
            event.setStatus("PUBLISHED");
            event.setPublishedAt(clock.instant());
            repository.save(event);
            if (failing) { log.info("Outbox publishing recovered"); failing = false; }
        }
    }
}
```

Dùng trong ServiceImpl:

```java
@Transactional
public void markPaid(UUID orderId, ...) {
    Order order = orders.findByIdForUpdate(orderId).orElseThrow(...);
    if (order.getStatus() != OrderStatus.PENDING_PAYMENT) return;              // idempotent
    order.setStatus(OrderStatus.PAID);
    order.setPaidAt(paidAt);
    outbox.append("order.paid", order.getId(), order.getEventId(), paidAt, Map.of(
            "orderId", order.getId(), "customerId", order.getCustomerId(),
            "totalAmount", order.getTotalAmount(), "currency", order.getCurrency(),
            "paidAt", paidAt, "items", items));
}
```

Một instance publisher trên mỗi service là đủ cho quy mô nhỏ; chạy nhiều instance thì cần khóa (`SELECT ... FOR UPDATE SKIP LOCKED`) hoặc leader election.

### 9.18. Consumer Kafka: decode, validate, dedup, DLQ

```java
// messaging/event/BusinessEvent.java
public interface BusinessEvent {
    UUID messageId();      // dedup
    String eventType();    // phải bằng topic
    Instant occurredAt();
    UUID eventId();
    UUID aggregateId();    // phải bằng Kafka key
}

// messaging/event/OrderPaidEvent.java
public record OrderPaidEvent(
        @NotNull UUID messageId, @NotBlank String eventType, @NotNull Instant occurredAt, @NotNull UUID eventId,
        @NotNull UUID orderId, @NotNull UUID customerId, @NotBlank String currency,
        @NotNull @PositiveOrZero BigDecimal totalAmount, @NotNull Instant paidAt,
        @NotEmpty List<@NotNull @Valid Item> items) implements BusinessEvent {
    @Override public UUID aggregateId() { return orderId; }
    public record Item(@NotNull UUID ticketTypeId, @NotBlank String ticketTypeName, @Positive int quantity,
                       @NotNull BigDecimal unitPrice, @NotNull BigDecimal lineTotal) {}
}
```

```java
// messaging/EventDecoder.java — cổng kiểm tra hợp đồng
@Component
public class EventDecoder {
    private final ObjectMapper mapper;
    private final Validator validator;

    public EventDecoder(ObjectMapper mapper, Validator validator) {
        this.mapper = mapper.copy()                                 // mapper riêng, không ảnh hưởng REST
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT);
        // + module deserializer UUID chỉ nhận chuỗi chuẩn 36 ký tự
        this.validator = validator;
    }

    public <T extends BusinessEvent> T decode(String body, Class<T> type, String topic, String key) {
        try {
            T event = mapper.readValue(body, type);
            if (event == null || !validator.validate(event).isEmpty()
                    || !topic.equals(event.eventType())
                    || !event.aggregateId().toString().equals(key)) {
                throw new InvalidEventException("Invalid event contract");
            }
            return event;
        } catch (JsonProcessingException | IllegalArgumentException error) {
            throw new InvalidEventException("Invalid event JSON");     // không đưa payload vào message lỗi
        }
    }
}
```

```java
// messaging/AnalyticsEventConsumer.java — chỉ định tuyến, không nghiệp vụ
@Component
public class AnalyticsEventConsumer {
    private final EventDecoder decoder;
    private final AnalyticsProjectionService service;

    // constructor ...

    @KafkaListener(topics = {"order.paid", "order.refunded"})
    public void onEvent(ConsumerRecord<String, String> record) {
        try {
            switch (record.topic()) {
                case "order.paid" -> service.handlePaid(decoder.decode(record.value(), OrderPaidEvent.class, record.topic(), record.key()));
                case "order.refunded" -> service.handleRefunded(decoder.decode(record.value(), OrderRefundedEvent.class, record.topic(), record.key()));
                default -> throw new InvalidEventException("Unsupported topic");
            }
        } catch (DuplicateMessageException duplicate) {
            // Transaction claim trùng đã rollback; message này đã xử lý trước đó → ACK bình thường.
        }
    }
}
```

```java
// repository/ProjectionRepository.java — claim dedup bằng INSERT, cùng transaction với projection
public void claim(UUID messageId, Instant now) {
    try {
        jdbc.update("INSERT INTO processed_events(id, processed_at) VALUES (?, ?)", messageId.toString(), Timestamp.from(now));
    } catch (DuplicateKeyException duplicate) {
        throw new DuplicateMessageException();      // chỉ đổi đúng lỗi trùng của INSERT claim
    }
}

// service/impl/AnalyticsProjectionServiceImpl.java
@Override
@Transactional
public void handlePaid(OrderPaidEvent event) {
    validateTotals(event);                          // sai hợp đồng → InvalidEventException → DLQ, không retry
    repository.claim(event.messageId(), clock.instant());
    // UPSERT số liệu ... (lỗi ở đây rollback cả claim → message được retry)
    events.publishEvent(new DashboardChangedEvent(event.eventId()));   // xử lý AFTER_COMMIT
}
```

```java
// config/KafkaConfig.java — retry 1/2/4 giây, sai hợp đồng đi thẳng DLQ
@Configuration
public class KafkaConfig {
    @Bean
    DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<Object, Object> template) {
        var recoverer = new DeadLetterPublishingRecoverer(template,
                (record, ex) -> new TopicPartition("analytics.dlq", record.partition()));
        recoverer.setFailIfSendResultIsError(true);          // DLQ lỗi thì không commit offset nguồn
        recoverer.setExceptionHeadersCreator((headers, ex, key, names) ->   // chỉ ghi loại lỗi, không ghi payload/PII
                headers.add("myapp-error", NestedExceptionUtils.getMostSpecificCause(ex).getClass().getSimpleName()
                        .getBytes(StandardCharsets.UTF_8)));
        var backOff = new ExponentialBackOffWithMaxRetries(3);
        backOff.setInitialInterval(1000);
        backOff.setMultiplier(2);
        backOff.setMaxInterval(4000);
        var handler = new DefaultErrorHandler(recoverer, backOff);
        handler.addNotRetryableExceptions(InvalidEventException.class);
        return handler;
    }
}
```

Consumer có tác dụng ngoài DB (gửi email): **không** bọc SMTP trong transaction lớn. Mẫu EventHub Notification:

1. Transaction ngắn: tạo batch + một target (EMAIL/IN_APP) cho từng người nhận.
2. Với mỗi EMAIL chưa `SENT`: transaction ngắn claim lease 120 giây kèm lease token → gọi SMTP ngoài transaction (một thread nhỏ gia hạn lease trong lúc chờ) → transaction ngắn đánh dấu `SENT` bằng đúng lease token (mất lease thì báo lỗi).
3. Chỉ ghi `processed_events` + batch `COMPLETE` khi mọi target đã `SENT`.
4. Target đang bị worker khác giữ lease → ném `DeliveryInProgressException`; error handler dùng `FixedBackOff(5000, 30)` cho riêng lỗi này.

Không hứa exactly-once email; dedup theo từng người nhận.

### 9.19. Scheduler

```java
@Component
public class OrderExpiryScheduler {
    private static final int BATCH_SIZE = 100;
    // repository, expiryService, ticketClient, clock ...

    @Scheduled(fixedDelayString = "${myapp.order.expiry-delay-ms:10000}")
    public void expireDue() {
        Instant now = clock.instant();
        for (UUID orderId : orders.findExpiredIds(OrderStatus.PENDING_PAYMENT, now, PageRequest.of(0, BATCH_SIZE))) {
            try {
                // Mỗi đơn một transaction (bean riêng); trả về reservationId nếu thắng CAS.
                expiryService.expire(orderId, now).ifPresent(ticketClient::releaseQuietly);  // HTTP sau commit
            } catch (RuntimeException error) {
                log.warn("Cannot expire order {}: {}", orderId, error.getClass().getSimpleName());
            }
        }
    }
}
```

Quy tắc: lấy ID theo lô có index, xử lý từng phần tử trong transaction riêng, một phần tử lỗi không chặn cả lô, thời gian lấy từ `Clock`, chu kỳ cấu hình được.

Tham chiếu EventHub cho mục 9: `order-service/` (security, client, outbox, scheduler, idempotency), `ticket-service/config/CallerAuthenticationConverter.java` (S2S), `notification-service/messaging` + `config/KafkaConfig.java`, `analytics-service/repository/ProjectionRepository.java`, `event-service/repository/EventRepository.java`, `auth-service/mapper/UserProfileMapper.java`.

---

## 10. Quy ước dữ liệu và database

### 10.1. Kiểu dữ liệu

| Loại | Java | MySQL | JSON/OpenAPI | Ghi chú |
|---|---|---|---|---|
| ID mọi bảng của hệ thống | `UUID` | `CHAR(36)` | `string, format: uuid` | Không AUTO_INCREMENT, không nhận số thay UUID |
| ID ngoài (mã giao dịch provider) | `String` | `VARCHAR(100)` | `string` | Không ép UUID |
| Tiền | `BigDecimal` | `DECIMAL(14,2)` | `number` (≤ 2 chữ số thập phân) | Không `double`/`float` |
| Thời điểm nghiệp vụ | `Instant` | `TIMESTAMP` hoặc `DATETIME(6)` (UTC) | ISO-8601 UTC `...Z` | JDBC `serverTimezone=UTC`, `hibernate.jdbc.time_zone: UTC` |
| Ngày báo cáo | `LocalDate` | `DATE` | `YYYY-MM-DD` | Tính theo múi giờ nghiệp vụ cấu hình (vd `Asia/Ho_Chi_Minh`) |
| Enum | `enum` trong `common` | `VARCHAR(n)` + `CHECK (... IN (...))` | `string enum` | `@Enumerated(EnumType.STRING)`, không dùng MySQL ENUM |
| JSON tự do | `String` + `@JdbcTypeCode(SqlTypes.JSON)` | `JSON` | object | Dùng cho payload outbox, layout |
| Token opaque (QR…) | `String` | `VARCHAR` | `string` | Không dùng UUID làm token bí mật |

`TIMESTAMP` của MySQL hết hạn năm 2038 và mang logic timezone của session; bảng mới ưu tiên `DATETIME(6)` lưu UTC.

### 10.2. Đặt tên
- Bảng: snake_case số nhiều (`orders`, `order_items`, `ticket_types`). Cột: snake_case. Java: camelCase.
- Index `idx_<bảng>_<cột>`, unique `uk_<bảng>_<ý nghĩa>`, FK để MySQL tự đặt hoặc `fk_<bảng>_<bảng>`.
- Topic Kafka: `<aggregate>.<sự kiện quá khứ>` (`order.paid`, `ticket.checked-in`), DLQ `<service>.dlq`.
- Database: `<app>_<service>` (`myapp_order`).

### 10.3. Quy tắc dữ liệu
- **Snapshot dữ liệu tại thời điểm giao dịch:** giá, tên hạng vé, email người mua, giờ bắt đầu sự kiện được chép vào đơn lúc tạo. Không tra lại giá mới khi hoàn tiền hay gửi email.
- **Tổng tiền tính ở server** từ dữ liệu đã snapshot; `CHECK (line_total = quantity * unit_price)` ở DB.
- **Không xóa cứng dữ liệu nghiệp vụ:** "hủy", "thu hồi", "khóa" là đổi trạng thái. Khi cần cờ `deleted`, query phải lọc rõ; `repository.delete()` không tự thành soft delete.
- **Invariant kho đặt cả ở code và DB:** ví dụ `total_quota = available + reserved + sold`, các lượng ≥ 0.
- **Không có bảng kho riêng** khi số lượng gắn với một dòng cấu hình (gộp vào `ticket_types`), tránh hai nguồn sự thật.
- `docs/database/<service>/init.sql` là schema tham chiếu; migration trong service mới là thứ chạy thật. Hai nơi phải đồng bộ (EventHub có `node docs/database/render-erd.mjs --check`).

---

## 11. Nhất quán dữ liệu giữa các service

### 11.1. Bộ công cụ

| Vấn đề | Kỹ thuật | Cài đặt |
|---|---|---|
| Client gửi lại do mạng | `Idempotency-Key` header | UNIQUE `(user_id, idempotency_key)` + `request_hash` SHA-256; cùng key cùng hash → 200 kết quả cũ; khác hash → 409 `IDEMPOTENCY_KEY_REUSED` |
| Service gọi lại API nội bộ | Idempotent theo khóa nghiệp vụ | `reservations UNIQUE(order_id)`; `confirm` lần 2 trả bộ vé cũ |
| Hai request cùng đổi trạng thái | CAS hoặc `SELECT ... FOR UPDATE` | `UPDATE ... WHERE status = :expected`, kiểm số dòng = 1 |
| Tranh kho | UPDATE có điều kiện / khóa theo thứ tự ID | `WHERE available >= :qty`; `findAllByIdsForUpdate ... order by id` |
| Ràng buộc "tối đa một" | UNIQUE trên generated column | `pending_slot` chỉ có giá trị khi `PENDING_PAYMENT` |
| Ghi DB + phát message | Transactional outbox | Mục 9.17 |
| Consumer nhận trùng | Claim `processed_events.id = messageId` cùng transaction | Mục 9.18 |
| Bước sau lỗi khi bước trước đã thành công | Bù trừ (compensation) | Lưu đơn lỗi → `release` chỗ đã giữ |
| Lỗi tạm thời sau khi đã nhận tiền | Trạng thái bền vững + worker retry | Đơn `PAID` mà `tickets_confirmed_at IS NULL` → `TicketConfirmationScheduler` gọi lại `confirm` |
| Tiền về nhưng không giao được hàng | Đối soát (reconciliation) | Payment `SUCCEEDED` khác `order.payment_id` hiện trong danh sách cho ADMIN xử lý |
| Webhook provider gửi lặp | UNIQUE `(provider, provider_event_id)` + `payload_hash` | Hai payload khác nhau cùng key → báo lỗi/đối soát |
| Tài nguyên giữ tạm | TTL + scheduler hết hạn ở cả hai phía | Order và Ticket cùng hạn 10 phút; release lỗi thì phía Ticket vẫn tự trả |

### 11.2. Máy trạng thái
- Mỗi aggregate có enum trạng thái và bảng chuyển hợp lệ ghi trong tài liệu (ví dụ `PENDING_PAYMENT → PAID|FAILED|EXPIRED|CANCELLED`, `PAID → REFUNDED`).
- Chuyển trạng thái bằng sub-resource POST (`/events/{id}/submit`, `/orders/{id}/cancel`), không PATCH field `status`.
- Chỉ bên thắng CAS mới phát message cho chuyển trạng thái đó; bên thua không phát lại.
- Thao tác lặp trên trạng thái đích trả kết quả cũ (idempotent), thao tác từ trạng thái sai trả 409.

### 11.3. Luồng mẫu có tiền (đã chạy ở EventHub)

```mermaid
sequenceDiagram
    participant C as Client
    participant G as Gateway
    participant O as Order
    participant T as Ticket
    participant P as Payment provider
    participant K as Kafka
    C->>G: POST /api/v1/orders (Idempotency-Key)
    G->>O: JWT CUSTOMER
    O->>T: POST /internal/reservations (orderId sinh trước, token S2S)
    T-->>O: reservation + expiresAt (giữ 10 phút)
    O->>O: lưu đơn PENDING_PAYMENT (lỗi → release)
    O-->>C: 201 OrderResponse
    C->>O: POST /orders/{id}/payment → paymentUrl
    C->>P: thanh toán
    P->>O: IPN (chữ ký HMAC) → PAID trong transaction
    O->>T: POST /internal/reservations/{id}/confirm (idempotent)
    T->>T: phát vé + outbox ticket.issued
    O->>O: tickets_confirmed_at + outbox order.paid
    T-->>K: ticket.issued (outbox publisher)
    O-->>K: order.paid
    K-->>Notification: email QR
    K-->>Analytics: doanh số + push dashboard
```

IPN của provider: kiểm thứ tự chữ ký → tìm payment → số tiền → đã xử lý chưa → áp kết quả; luôn trả HTTP 200 kèm mã phản hồi của provider để provider không gửi lại vô hạn. Trang return URL ở frontend không tin tham số trên URL: gửi nguyên tham số lên endpoint `verify` để server kiểm chữ ký.

---

## 12. Bảo mật: Identity Provider, JWT, S2S

### 12.1. Thiết kế realm Keycloak

Realm export ở `infrastructure/keycloak/<realm>-realm.json`, container chạy `start-dev --import-realm` (realm đã có thì bỏ qua).

| Thành phần | Cấu hình |
|---|---|
| Realm role | `CUSTOMER`, `ORGANIZER`, `ADMIN` (role kỹ thuật như `offline_access` bị converter bỏ qua) |
| Client `myapp-frontend` | public (nếu cần) |
| Client `myapp-auth-service` | confidential, `directAccessGrantsEnabled` (password grant cho login), `serviceAccountsEnabled` (gọi admin API quản lý user) |
| Client `myapp-<svc>-service` | confidential, chỉ `serviceAccountsEnabled` (client_credentials để gọi `/internal/**`) |
| Audience mapper | Mapper thêm `aud = myapp-api` vào mọi access token; mọi service kiểm audience |
| Token | `accessTokenLifespan: 300` (5 phút), `ssoSessionMaxLifespan: 604800` (7 ngày), `revokeRefreshToken: true` (xoay vòng) |
| Issuer | Cố định `KC_HOSTNAME=http://localhost:8180` để token lấy từ máy hay từ container đều cùng issuer; service trong Docker gọi JWK qua `http://keycloak:8080` (`KC_HOSTNAME_BACKCHANNEL_DYNAMIC=true`) |
| SMTP realm | Trỏ Mailpit khi dev (xác minh email, quên mật khẩu) |
| User demo | Mỗi role một user, mật khẩu ghi trong comment compose/README dev |

### 12.2. Auth Service là facade
- Frontend **không** gọi Keycloak trực tiếp. `POST /api/v1/auth/login` → Auth gọi token endpoint (password grant) bằng client confidential → trả `accessToken` + `expiresIn` trong body, đặt refresh token vào cookie.
- Cookie refresh: tên cố định (vd `myapp_refresh`), `HttpOnly`, `SameSite=Strict`, `Path=/api/v1/auth` (chỉ gửi kèm login/refresh/logout), `Secure` bật khi HTTPS. Không log giá trị cookie.
- `POST /api/v1/auth/refresh` đọc cookie, xoay vòng, ghi cookie mới; lỗi thì xóa cookie, trả 401.
- `POST /api/v1/auth/logout` kết thúc phiên Keycloak và xóa cookie.
- Đăng ký: OTP email (rate limit theo email) → `verificationToken` → tạo user ở Keycloak + hồ sơ ở DB Auth (khóa theo `keycloak_sub`).
- Auth chỉ lưu hồ sơ nghiệp vụ (họ tên, SĐT, avatar); mật khẩu/phiên thuộc Keycloak.
- Lỗi OIDC của Keycloak được dịch sang `ErrorCode` của hệ thống (`INVALID_CREDENTIALS`, `ACCOUNT_LOCKED`, ...).

```java
@Component
class RefreshCookie {
    static final String NAME = "myapp_refresh";
    private static final String PATH = "/api/v1/auth";
    private final boolean secure;

    RefreshCookie(@Value("${myapp.auth.refresh-cookie.secure:false}") boolean secure) { this.secure = secure; }

    void write(HttpServletResponse response, String refreshToken, long maxAgeSeconds) {
        response.addHeader(HttpHeaders.SET_COOKIE, build(refreshToken, Duration.ofSeconds(maxAgeSeconds)).toString());
    }
    void clear(HttpServletResponse response) {
        response.addHeader(HttpHeaders.SET_COOKIE, build("", Duration.ZERO).toString());
    }
    private ResponseCookie build(String value, Duration maxAge) {
        return ResponseCookie.from(NAME, value).httpOnly(true).secure(secure)
                .sameSite("Strict").path(PATH).maxAge(maxAge).build();
    }
}
```

### 12.3. Xác minh JWT ở mọi nơi
- Gateway và từng service đều xác minh: RS256 qua JWK, issuer, audience, exp/nbf.
- Converter fail closed: `sub` phải là UUID, đúng một business role, có `exp`.
- `email` chỉ dùng khi `email_verified = true`. Nghiệp vụ cần email đã xác minh (tạo đơn) thì từ chối `EMAIL_NOT_VERIFIED` (403).
- Role không thay kiểm tra sở hữu: ORGANIZER chỉ sửa sự kiện của mình (`findByIdAndOrganizerId`, CAS có `organizer_id`).

### 12.4. Service-to-service
- Service gọi lấy token `client_credentials` (cache, làm mới trước hạn 30 giây, bỏ cache khi bị 401).
- Service nhận map `azp` → `ROLE_SVC_<TÊN>`; SecurityConfig mở đúng nhóm `/internal/**` cho đúng role. Service khác có token hợp lệ vẫn bị 403.
- `/internal/**` bị Gateway `denyAll`, không có route công khai.

### 12.5. Header và CORS
- Gateway xóa mọi header danh tính/proxy client tự gửi (`X-User-Id`, `X-Role`, `X-Forwarded-*`, `Forwarded`, `X-Request-Id`, ...), sinh `X-Request-Id` mới.
- Gateway là nơi duy nhất trả CORS; origin liệt kê cụ thể (cấm `*` khi `allowCredentials=true`), method và header whitelist (`Authorization`, `Content-Type`, `Idempotency-Key`, `Accept`), expose `X-Request-Id`, `WWW-Authenticate`.
- Frontend và Gateway chạy cùng hostname khi dev (`localhost` với `localhost`), nếu không cookie `SameSite=Strict` không được gửi.

---

## 13. API Gateway

### 13.1. Route
Route theo service sở hữu, **chỉ liệt kê path có thật**, không mở `/api/v1/**` chung chung.

```yaml
spring:
  cloud:
    gateway:
      server:
        webflux:
          x-forwarded: { enabled: false }     # tự đặt X-Forwarded-For từ IP kết nối thật
          forwarded: { enabled: false }
          httpclient:
            connect-timeout: 2000
            response-timeout: 10s
          routes:
            - id: auth-service
              uri: ${AUTH_SERVICE_URI:http://localhost:8081}
              predicates:
                - Path=/api/v1/auth/**,/api/v1/me/**,/api/v1/admin/users,/api/v1/admin/users/**
            - id: order-service-slow          # route riêng cho API gọi provider: timeout dài hơn
              uri: ${ORDER_SERVICE_URI:http://localhost:8084}
              predicates:
                - Path=/api/v1/orders/{id}/payment/verify,/api/v1/admin/refunds/{id}/approve
              metadata:
                response-timeout: 40000
            - id: order-service
              uri: ${ORDER_SERVICE_URI:http://localhost:8084}
              predicates:
                - Path=/api/v1/orders,/api/v1/orders/me,/api/v1/orders/{id},/api/v1/orders/{id}/cancel,/api/v1/payments/vnpay/ipn
            - id: analytics-ws
              uri: ${ANALYTICS_WS_URI:ws://localhost:8086}
              predicates:
                - Path=/ws/dashboard

management:
  endpoints.web.exposure.include: health     # chỉ health
  endpoint.health.show-details: never
```

Route cụ thể (timeout dài) đặt **trước** route chung cùng service. Gateway không retry request ghi và không tự trả ACK thay service.

### 13.2. Security ở Gateway (WebFlux)

```java
@Configuration
@EnableWebFluxSecurity
public class SecurityConfig {
    @Bean
    SecurityWebFilterChain chain(ServerHttpSecurity http, ReactiveJwtDecoder decoder,
                                 @Value("${myapp.security.role-claim}") String roleClaim) {
        ServerAuthenticationEntryPoint unauthorized = (exchange, e) -> {
            exchange.getResponse().getHeaders().set("WWW-Authenticate", "Bearer");
            return GatewayErrorWriter.write(exchange, HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Authentication required");
        };
        ServerAccessDeniedHandler forbidden = (exchange, e) ->
                GatewayErrorWriter.write(exchange, HttpStatus.FORBIDDEN, "FORBIDDEN", "Access denied");
        return http
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .logout(ServerHttpSecurity.LogoutSpec::disable)
                .requestCache(ServerHttpSecurity.RequestCacheSpec::disable)
                .cors(Customizer.withDefaults())
                .authorizeExchange(auth -> auth
                        .pathMatchers("/internal/**", "/api/v1/internal/**").denyAll()
                        .pathMatchers(HttpMethod.GET, "/actuator/health").permitAll()
                        .pathMatchers("/actuator/**").denyAll()
                        .pathMatchers(HttpMethod.POST, "/api/v1/auth/login", "/api/v1/auth/register",
                                "/api/v1/auth/refresh", "/api/v1/auth/logout").permitAll()
                        // ... chép đúng luật method + path của từng service ...
                        .anyExchange().denyAll())
                .oauth2ResourceServer(rs -> rs
                        .jwt(jwt -> jwt.jwtDecoder(decoder).jwtAuthenticationConverter(new BusinessRoleConverter(roleClaim)))
                        .authenticationEntryPoint(unauthorized).accessDeniedHandler(forbidden))
                .exceptionHandling(e -> e.authenticationEntryPoint(unauthorized).accessDeniedHandler(forbidden))
                .build();
    }
}
```

Luật ở Gateway là bản sao luật của service (chặn sớm); service vẫn tự kiểm. Khi thêm endpoint phải sửa **ba chỗ**: controller + SecurityConfig service, route Gateway, SecurityConfig Gateway.

### 13.3. Filter
- `RequestContextWebFilter` (`@Order(HIGHEST_PRECEDENCE)`): sinh `X-Request-Id`, gắn vào request xuống và response (kể cả 401/403), xóa header không tin cậy, lưu IP kết nối thật vào attribute.
- `ClientIpHeadersFilter` (`HttpHeadersFilter`, chạy cuối): đặt lại `X-Forwarded-For` = IP thật (service cần IP cho provider thanh toán).
- `AccessLogGlobalFilter`: một dòng mỗi request: requestId, method, path (bỏ query string vì IPN chứa chữ ký), route, status, thời gian; không log header Authorization/cookie/body.
- `GatewayErrorWebExceptionHandler` + `GatewayErrorWriter`: lỗi do chính Gateway sinh theo format `{code, message, timestamp, path}`: 401 `UNAUTHORIZED`, 403 `FORBIDDEN`, 404 `ROUTE_NOT_FOUND`, 503 `SERVICE_UNAVAILABLE` (service không kết nối được), 504 `GATEWAY_TIMEOUT` (quá hạn chờ, không khẳng định downstream đã rollback). Không lộ host downstream. Lỗi hợp lệ của service đi qua nguyên vẹn.
- Khi đặt sau reverse proxy/TLS: chuyển sang tin `X-Forwarded-For` của proxy đó.

---

## 14. Quy ước REST API

| Mục | Quy ước |
|---|---|
| Tiền tố | `/api/v1` public, `/api/v1/admin` cho ADMIN, `/internal` nội bộ |
| Resource | danh từ số nhiều, kebab-case: `/ticket-types`, `/notification-templates` |
| Của tôi | `/me` hoặc `/<resource>/me`: `/api/v1/orders/me`, `/api/v1/me/profile` |
| Chuyển trạng thái | POST sub-resource: `/events/{id}/submit`, `/orders/{id}/cancel`, `/admin/refunds/{id}/approve` |
| Lồng resource | khi resource con thuộc cha: `/events/{eventId}/ticket-types` |
| Status code | Tạo mới `201` + body; idempotent replay `200`; cập nhật không body `204`; GET `200` DTO/Page |
| Phân trang | `?page=0&size=20&sort=createdAt,desc&sort=id,desc`; trả `{content, page{size,number,totalElements,totalPages}}`; size max 100; sort whitelist |
| Lọc | query param rõ nghĩa: `?status=SUBMITTED`, `?unreadOnly=true` |
| Header đặc biệt | `Authorization: Bearer`, `Idempotency-Key` (POST tạo tài nguyên có tiền/kho) |
| Lỗi | `{code, message, timestamp, path}` + trường phụ theo code (vd `takenSeatIds`) |
| Thời gian | ISO-8601 UTC; client hiển thị theo giờ địa phương |
| Tiền | number, kèm `currency` |
| Hợp đồng | OpenAPI 3.0.3 trong `docs/api/`, cập nhật cùng thay đổi |

Danh mục endpoint trong `services.md` theo mẫu: `| Method | Path | Quyền | Mục đích |`.

---

## 15. Quy ước Kafka

### 15.1. Envelope (phẳng, không bọc)

```json
{
  "messageId": "10000000-0000-4000-8000-000000000001",
  "eventType": "order.paid",
  "occurredAt": "2026-10-27T03:00:00Z",
  "eventId": "30000000-0000-4000-8000-000000000001",
  "orderId": "20000000-0000-4000-8000-000000000001",
  "totalAmount": 1000000.00,
  "items": [{ "ticketTypeId": "...", "quantity": 2, "unitPrice": 500000.00, "lineTotal": 1000000.00 }]
}
```

| Field | Quy tắc |
|---|---|
| `messageId` | UUID sinh một lần khi ghi outbox; retry/replay giữ nguyên; consumer dedup theo nó |
| `eventType` | = tên topic; consumer kiểm khớp topic thật |
| `occurredAt` | thời điểm nghiệp vụ gốc UTC, không phải lúc gửi lại |
| `eventId` / ID nghiệp vụ | UUID; đặt tên rõ để không nhầm với `messageId` |

### 15.2. Topic, key, partition
- Tên `<aggregate>.<quá khứ>`; mỗi topic một producer sở hữu.
- Key = ID aggregate (`orderId.toString()`, `ticketId.toString()`) để giữ thứ tự theo aggregate trong một topic. Hai topic khác nhau không giữ thứ tự với nhau: projection phải chịu được đảo thứ tự (lưu trạng thái từng phần tử, vd attendance theo từng vé).
- Topic tạo bằng script `infrastructure/kafka/init-topics.sh` (`--if-not-exists`), broker tắt `auto.create.topics.enable`. Dev: 3 partition, replication factor 1.
- Mỗi consumer service một `group-id`; DLQ riêng `<service>.dlq`, key gốc, payload gốc.

### 15.3. Serialization
- Producer: `StringSerializer` với payload JSON đã serialize trong outbox (hoặc `JsonSerializer` với `spring.json.add.type.headers=false`).
- Consumer: `StringDeserializer` + `EventDecoder` tự parse/validate, không phụ thuộc Java type header hay tên class của producer.
- Payload sai hợp đồng: không retry, đi DLQ. Lỗi tạm thời: retry có backoff, hết lượt thì DLQ. Gửi DLQ thất bại thì không commit offset.

### 15.4. Tài liệu
`docs/kafka/events.md`: bảng topic | producer | consumer | key, payload từng topic, điều kiện phát, ví dụ JSON; `docs/kafka/samples/*.json`; `docs/kafka/flows.md`: sơ đồ publisher → topic → consumer.

---

## 16. WebSocket realtime

Mẫu EventHub Analytics dashboard (STOMP qua Spring WebSocket, route riêng ở Gateway):

- Endpoint `/ws/<name>` native WebSocket, `setAllowedOrigins` cụ thể (cấm `*`).
- Handshake public ở Gateway; JWT gửi trong header frame STOMP `CONNECT`, kiểm bằng `ChannelInterceptor` inbound (cùng decoder/converter với REST). `SUBSCRIBE` kiểm quyền theo destination (vd organizer chỉ nghe sự kiện của mình).
- Interceptor outbound chặn `MESSAGE` khi phiên đã hết hạn token.
- Simple broker `/topic/<scope>/`, `setPreservePublishOrder(true)`.
- Giới hạn transport: message 64 KiB, send buffer 512 KiB, send timeout 10s, time-to-first-message 15s.
- Push sau commit: projection phát `ApplicationEvent` → `@TransactionalEventListener(AFTER_COMMIT)` đọc snapshot mới (bean `REQUIRES_NEW`) → `SimpMessagingTemplate.convertAndSend`. Push lỗi chỉ log, không ảnh hưởng dữ liệu đã commit.
- Simple broker chỉ đúng với một instance; nhiều instance cần broker relay (RabbitMQ/ActiveMQ) hoặc Redis pub/sub.

---

## 17. Frontend (Next.js)

### 17.1. Cấu trúc

```text
front-end/
├── AGENTS.md                    # quy tắc cố định cho người/AI viết frontend
├── .env.example                 # NEXT_PUBLIC_API_BASE_URL=http://localhost:8080
├── components.json              # shadcn/ui (style new-york, cssVariables)
├── next.config.ts
├── scripts/                     # script prebuild (copy asset) nếu cần
├── public/
└── src/
    ├── app/                     # App Router
    │   ├── (public)/            # trang khách: trang chủ, danh sách, chi tiết
    │   ├── (auth)/              # login, register, forgot-password
    │   ├── (customer)/          # checkout, orders, tickets, profile, notifications
    │   ├── organizer/[[...section]]/page.tsx   # dashboard 1 route, chia section
    │   ├── admin/[[...section]]/page.tsx
    │   ├── layout.tsx, loading.tsx, error.tsx, not-found.tsx, globals.css
    ├── components/
    │   ├── ui/                  # shadcn/ui, hạn chế sửa tay
    │   ├── features/<domain>/   # component theo nghiệp vụ (event/, order/, ticket/, dashboard/, auth/)
    │   └── providers.tsx        # QueryClient, MotionConfig, Toaster, bootstrap session
    ├── hooks/
    │   └── use-api.ts           # hook TanStack Query + useAction + useSession
    ├── lib/
    │   ├── api/
    │   │   ├── client.ts        # api client DUY NHẤT
    │   │   ├── endpoints.ts     # hàm gọi theo service, khớp OpenAPI
    │   │   ├── adapters.ts      # DTO backend → kiểu giao diện
    │   │   └── errors.ts        # ApiError + bảng code → câu tiếng Việt
    │   ├── auth/session.ts      # trạng thái phiên (external store)
    │   ├── labels.ts            # nhãn enum → chữ hiển thị
    │   └── utils.ts             # cn(), format tiền/ngày
    ├── schemas/forms.ts         # Zod schema cho form
    └── types/
        ├── api.ts               # kiểu DTO đúng như backend (SpringPage<T>, ...)
        └── index.ts             # kiểu giao diện
```

Luồng dữ liệu: `component → hooks/use-api.ts → lib/api/endpoints.ts → lib/api/client.ts → Gateway`; dữ liệu trả về đi qua `adapters.ts` trước khi tới component. Component không `fetch` trực tiếp.

### 17.2. API client

```ts
// lib/api/client.ts
export const API_BASE_URL = (process.env.NEXT_PUBLIC_API_BASE_URL ?? "http://localhost:8080").replace(/\/$/, "");
const PREFIX = "/api/v1";

let accessToken: string | null = null;        // CHỈ trong bộ nhớ, không localStorage/sessionStorage
let expiresAt = 0;
let refreshing: Promise<boolean> | null = null;

export function setAccessToken(token: string | null, expiresInSeconds = 0) {
  accessToken = token;
  expiresAt = token ? Date.now() + expiresInSeconds * 1000 : 0;
  sessionListeners.forEach((fn) => fn(Boolean(token)));
}

/** Gộp các lần refresh đồng thời thành một request. Trả false khi phiên đã hết. */
export function refreshAccessToken(): Promise<boolean> {
  if (!refreshing) {
    refreshing = (async () => {
      try {
        const res = await fetch(`${API_BASE_URL}${PREFIX}/auth/refresh`, { method: "POST", credentials: "include" });
        if (!res.ok) { setAccessToken(null); return false; }
        const body = (await res.json()) as { accessToken: string; expiresIn: number };
        setAccessToken(body.accessToken, body.expiresIn);
        return true;
      } catch { setAccessToken(null); return false; }
      finally { refreshing = null; }
    })();
  }
  return refreshing;
}

/** Trả JSON hoặc undefined (204). Lỗi luôn là ApiError mang `code`. */
export async function api<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const auth = options.auth !== false;
  if (auth && accessToken && Date.now() > expiresAt - 15_000) await refreshAccessToken();  // làm mới sớm
  let res = await send(path, options, auth);
  if (res.status === 401 && auth) {
    if (await refreshAccessToken()) res = await send(path, options, true);              // thử lại đúng một lần
  }
  if (!res.ok) throw await toApiError(res);
  if (res.status === 204) return undefined as T;
  const text = await res.text();
  return (text ? JSON.parse(text) : undefined) as T;
}
```

`send` gắn `Authorization` khi có token, `credentials: "include"`, tự bỏ `Content-Type` với `FormData`, đổi lỗi mạng thành `ApiError("NETWORK_ERROR")`. `toApiError` đọc `code` từ body; không có thì suy theo status (`UNAUTHORIZED`, `FORBIDDEN`, `NOT_FOUND`, `SERVICE_UNAVAILABLE`, `GATEWAY_TIMEOUT`, `INTERNAL_ERROR`).

### 17.3. Endpoints, adapters, hooks

```ts
// lib/api/endpoints.ts — đường dẫn khớp docs/api/*-openapi.yaml
export const orderApi = {
  create: (body: CreateOrderDto, idempotencyKey: string) =>
    api<OrderDto>("/orders", { method: "POST", body, headers: { "Idempotency-Key": idempotencyKey } }),
  mine: (query: { page?: number; size?: number }) => api<SpringPage<OrderDto>>("/orders/me", { query }),
  cancel: (id: string) => api<OrderDto>(`/orders/${id}/cancel`, { method: "POST" }),
};
export const eventApi = {
  get: (id: string) => api<EventDto>(`/events/${id}`, { auth: false }),   // public: không gắn token
};
```

```ts
// hooks/use-api.ts
export function useSession() {
  const state = useSyncExternalStore(session.subscribe, session.get, session.server);
  return { ...state, ready: state.status !== "loading" };
}

/** Chặn bấm đúp + toast lỗi theo code. Dùng cho mọi nút ghi (tạo đơn, thanh toán, hoàn tiền). */
export function useAction() {
  const [busy, setBusy] = useState(false);
  const lock = useRef(false);
  async function run<T>(action: () => Promise<T>, success?: (value: T) => void) {
    if (lock.current) return;
    lock.current = true; setBusy(true);
    try { const r = await action(); success?.(r); return r; }
    catch (error) { toast.error(error instanceof Error ? error.message : "Chưa thể thực hiện thao tác."); }
    finally { lock.current = false; setBusy(false); }
  }
  return { busy, run };
}

export function useMyOrders(page: number) {
  const signedIn = useSignedIn();
  return useQuery({
    queryKey: ["orders", "me", page],
    queryFn: async () => { const p = await orderApi.mine({ page, size: 20 }); return { ...p, content: p.content.map(toOrder) }; },
    enabled: signedIn,
  });
}
```

```tsx
// components/providers.tsx
function makeQueryClient() {
  return new QueryClient({
    defaultOptions: {
      queries: {
        staleTime: 10_000,
        refetchOnWindowFocus: false,
        retry: (count, error) => count < 1 && !(error instanceof ApiError && error.status >= 400 && error.status < 500),
      },
    },
  });
}
// useEffect: session.bootstrap() (refresh bằng cookie rồi GET /auth/me);
// khi về anonymous thì removeQueries mọi key không public.
```

`lib/auth/session.ts` là external store (`get/subscribe/server`) với trạng thái `loading | anonymous | authenticated`, các hàm `bootstrap`, `login`, `logout`, `reloadUser`, `revalidate`.

### 17.4. Lỗi hiển thị

```ts
// lib/api/errors.ts
export const errors: Record<string, string> = {
  VALIDATION_ERROR: "Vui lòng kiểm tra lại thông tin đã nhập.",
  NETWORK_ERROR: "Không kết nối được máy chủ. Hãy kiểm tra mạng và thử lại.",
  SERVICE_UNAVAILABLE: "Hệ thống đang bận. Vui lòng thử lại sau ít phút.",
  CONCURRENT_UPDATE: "Dữ liệu vừa được thay đổi. Vui lòng tải lại rồi thử lại.",
  // ... mỗi ErrorCode backend một câu
};
export class ApiError extends Error {
  constructor(public code: string, public takenSeatIds: string[], public status: number, public body?: unknown) {
    super(errors[code] ?? "Đã có lỗi xảy ra. Vui lòng thử lại.");   // code lạ: câu chung, không crash
  }
}
```

### 17.5. Quy tắc UI bắt buộc
- Không hardcode URL backend; không gọi `/internal/**`.
- Không tự tính tiền gửi lên; giá/tổng/kết quả thanh toán lấy từ response.
- Nút ghi có trạng thái loading và không bấm đúp được (`useAction`).
- `Idempotency-Key` sinh một lần khi người dùng bắt đầu thao tác; retry do mạng giữ key; đổi lựa chọn thì đổi key.
- Hành động nguy hiểm (hủy, hoàn tiền, khóa tài khoản) có modal xác nhận, nút destructive, nêu hậu quả.
- Mọi màn hình dữ liệu có 4 trạng thái: skeleton, rỗng, lỗi + nút thử lại, có dữ liệu.
- Ẩn menu/chặn route theo role chỉ để UX; backend mới quyết định quyền.
- Chỉ hiện nút hành động hợp lệ với trạng thái hiện tại của aggregate.
- Đồng hồ đếm ngược chỉ để hiển thị; hạn thật do server quyết định.
- Tiền `Intl.NumberFormat("vi-VN")`, thời gian UTC từ server hiển thị theo giờ địa phương.
- Màu/token khai báo CSS variables, không rải mã màu; spacing hệ 4px/8px; tôn trọng `prefers-reduced-motion` (`MotionConfig reducedMotion="user"`).
- Responsive: bảng trên mobile chuyển card hoặc cuộn ngang.
- Trước khi xong: `npm run lint` và `npm run build` đều qua.

---

## 18. Service viết bằng ngôn ngữ khác (Python)

Dùng khi cần thư viện chỉ có ở hệ sinh thái khác (EventHub: nhận diện khuôn mặt với OpenCV/ONNX). Service vẫn theo hợp đồng chung:

```text
face-service/
├── app/
│   ├── main.py        # FastAPI app, route /api/v1/<x>/me (JWT user) và /internal/<x>/... (JWT S2S)
│   ├── config.py      # đọc biến môi trường, có mặc định local
│   ├── security.py    # TokenVerifier: PyJWT + JWK của Keycloak, kiểm issuer/audience/azp/role
│   ├── errors.py      # ApiError + respond() → {code, message, timestamp, path}
│   ├── store.py       # truy cập MySQL riêng (PyMySQL)
│   └── vision.py      # logic chuyên môn
├── migrations/V1__init.sql   # migration tự chạy lúc khởi động
├── requirements.txt          # pin version
├── tests/, tools/
└── Dockerfile
```

Quy tắc giữ nguyên: DB riêng, format lỗi chung, JWT qua JWK, `/internal/**` chỉ cho client service được phép, không log dữ liệu nhạy cảm (ảnh, embedding). Service phụ không biết nghiệp vụ chính; service gọi (Ticket) quyết định.

---

## 19. Hạ tầng, Docker và cách chạy

### 19.1. Ba file compose

| File | Dùng khi | Gồm |
|---|---|---|
| `docker-compose.yml` | Demo/chạy toàn bộ bằng một lệnh | Hạ tầng + MySQL từng service + mọi backend + frontend |
| `docker-compose.local.yml` | Dev chạy service bằng IDE/npm | Chỉ Kafka, Kafka UI, Keycloak (+DB), Mailpit; MySQL dùng bản cài trên máy |
| `docker-compose.infra.yml` | Biến thể chỉ hạ tầng | Kafka/Kafka UI/Mailpit… |

Cùng `name:` project để chia sẻ volume; không chạy hai file cùng lúc (trùng cổng).

### 19.2. Mẫu `docker-compose.yml`

```yaml
name: myapp

x-keycloak-env: &keycloak-env
  KEYCLOAK_ISSUER: http://localhost:8180/realms/myapp            # issuer trình duyệt thấy
  KEYCLOAK_JWK_SET_URI: http://keycloak:8080/realms/myapp/protocol/openid-connect/certs
  KEYCLOAK_SERVICE_TOKEN_URI: http://keycloak:8080/realms/myapp/protocol/openid-connect/token
  MYAPP_JWT_AUDIENCE: myapp-api

x-mysql: &mysql
  image: mysql:8.4
  healthcheck:
    test: ["CMD-SHELL", 'mysqladmin ping -h localhost -uroot -p"$$MYSQL_ROOT_PASSWORD" --silent']
    interval: 5s
    timeout: 5s
    retries: 20
    start_period: 20s
  restart: "no"
  networks: [myapp]

x-mysql-env: &mysql-env
  MYSQL_ROOT_PASSWORD: ${MYSQL_ROOT_PASSWORD:-root}
  MYSQL_ROOT_HOST: "%"

x-backend-env: &backend-env
  <<: *keycloak-env
  SERVER_PORT: "8080"                         # trong container mọi service nghe 8080
  DB_PORT: "3306"
  DB_USERNAME: root
  DB_PASSWORD: ${MYSQL_ROOT_PASSWORD:-root}
  JAVA_TOOL_OPTIONS: -XX:MaxRAMPercentage=75

services:
  kafka:
    image: apache/kafka:3.8.1
    hostname: kafka
    ports: ["127.0.0.1:29092:29092"]
    environment:
      CLUSTER_ID: <base64-uuid>
      KAFKA_NODE_ID: "1"
      KAFKA_PROCESS_ROLES: broker,controller
      KAFKA_LISTENERS: INTERNAL://:9092,EXTERNAL://:29092,CONTROLLER://:9093
      KAFKA_ADVERTISED_LISTENERS: INTERNAL://kafka:9092,EXTERNAL://localhost:29092
      KAFKA_LISTENER_SECURITY_PROTOCOL_MAP: INTERNAL:PLAINTEXT,EXTERNAL:PLAINTEXT,CONTROLLER:PLAINTEXT
      KAFKA_INTER_BROKER_LISTENER_NAME: INTERNAL
      KAFKA_CONTROLLER_LISTENER_NAMES: CONTROLLER
      KAFKA_CONTROLLER_QUORUM_VOTERS: 1@kafka:9093
      KAFKA_OFFSETS_TOPIC_REPLICATION_FACTOR: "1"
      KAFKA_TRANSACTION_STATE_LOG_REPLICATION_FACTOR: "1"
      KAFKA_TRANSACTION_STATE_LOG_MIN_ISR: "1"
      KAFKA_AUTO_CREATE_TOPICS_ENABLE: "false"
    volumes: [kafka_data:/var/lib/kafka/data]
    healthcheck:
      test: ["CMD", "/opt/kafka/bin/kafka-topics.sh", "--bootstrap-server", "kafka:9092", "--list"]
      interval: 10s
      retries: 15
    networks: [myapp]

  kafka-init:                                  # tạo topic rồi thoát, chạy lại an toàn
    image: apache/kafka:3.8.1
    entrypoint: ["/bin/bash", "/scripts/init-topics.sh"]
    volumes: ["./infrastructure/kafka/init-topics.sh:/scripts/init-topics.sh:ro"]
    depends_on: { kafka: { condition: service_healthy } }
    networks: [myapp]

  kafka-ui:
    image: provectuslabs/kafka-ui:v0.7.2
    ports: ["127.0.0.1:8089:8080"]
    environment:
      KAFKA_CLUSTERS_0_NAME: myapp-local
      KAFKA_CLUSTERS_0_BOOTSTRAPSERVERS: kafka:9092
    depends_on: { kafka-init: { condition: service_completed_successfully } }
    networks: [myapp]

  mailpit:
    image: axllent/mailpit:v1.20.5
    ports: ["127.0.0.1:1025:1025", "127.0.0.1:8025:8025"]
    networks: [myapp]

  keycloak-db:
    image: postgres:17-alpine
    environment: { POSTGRES_DB: keycloak, POSTGRES_USER: keycloak, POSTGRES_PASSWORD: keycloak_dev_password }
    volumes: [keycloak_db_data:/var/lib/postgresql/data]
    healthcheck: { test: ["CMD-SHELL", "pg_isready -U keycloak -d keycloak"], interval: 5s, retries: 10 }
    networks: [myapp]

  keycloak:
    image: quay.io/keycloak/keycloak:26.8.2
    command: start-dev --import-realm
    volumes: ["./infrastructure/keycloak/myapp-realm.json:/opt/keycloak/data/import/myapp-realm.json:ro"]
    environment:
      KC_BOOTSTRAP_ADMIN_USERNAME: admin
      KC_BOOTSTRAP_ADMIN_PASSWORD: admin_dev_password
      KC_DB: postgres
      KC_DB_URL_HOST: keycloak-db
      KC_DB_URL_DATABASE: keycloak
      KC_DB_USERNAME: keycloak
      KC_DB_PASSWORD: keycloak_dev_password
      KC_HOSTNAME: http://localhost:8180
      KC_HOSTNAME_BACKCHANNEL_DYNAMIC: "true"
      KC_HEALTH_ENABLED: "true"
    ports: ["8180:8080"]
    healthcheck:                                 # image không có curl
      test: ["CMD-SHELL", "exec 3<>/dev/tcp/127.0.0.1/9000 && printf 'GET /health/ready HTTP/1.0\\r\\n\\r\\n' >&3 && grep -q UP <&3"]
      interval: 10s
      retries: 30
      start_period: 60s
    depends_on: { keycloak-db: { condition: service_healthy } }
    networks: [myapp]

  order-db:
    <<: *mysql
    environment: { <<: *mysql-env, MYSQL_DATABASE: myapp_order }
    ports: ["33104:3306"]
    volumes: [order_mysql_data:/var/lib/mysql]

  order-service:
    image: myapp/order-service:local
    build: { context: ., dockerfile: order-service/Dockerfile }
    ports: ["8084:8080"]
    environment:
      <<: *backend-env
      DB_HOST: order-db
      DB_NAME: myapp_order
      TICKET_SERVICE_URL: http://ticket-service:8080
      SPRING_KAFKA_BOOTSTRAP_SERVERS: kafka:9092
      PAYMENT_HASH_SECRET: ${PAYMENT_HASH_SECRET:-}      # secret chỉ đến từ .env
    depends_on:
      order-db: { condition: service_healthy }
      kafka-init: { condition: service_completed_successfully }
      keycloak: { condition: service_healthy }
    restart: "no"
    networks: [myapp]

  api-gateway:
    image: myapp/api-gateway:local
    build: { context: ., dockerfile: api-gateway/Dockerfile }
    ports: ["8080:8080"]
    environment:
      <<: *keycloak-env
      SERVER_PORT: "8080"
      ORDER_SERVICE_URI: http://order-service:8080
      GATEWAY_CORS_ALLOWED_ORIGINS: http://localhost:3000
    depends_on: { keycloak: { condition: service_healthy } }
    networks: [myapp]

  frontend:                                    # không cần Dockerfile riêng
    image: node:22-slim
    working_dir: /app
    command: sh -c "npm ci --no-audit --no-fund && npm run build && exec npx next start -H 0.0.0.0 -p 3000"
    environment:
      NEXT_PUBLIC_API_BASE_URL: http://localhost:8080   # trình duyệt gọi qua cổng host
      NEXT_TELEMETRY_DISABLED: "1"
    volumes:
      - ./front-end:/app
      - frontend_node_modules:/app/node_modules     # tách node_modules khỏi máy host
      - frontend_next:/app/.next
    ports: ["3000:3000"]
    depends_on: { api-gateway: { condition: service_started } }
    networks: [myapp]

networks:
  myapp: { driver: bridge }

volumes:
  kafka_data:
  keycloak_db_data:
  order_mysql_data:
  frontend_node_modules:
  frontend_next:
```

Quy tắc compose:
- Hạ tầng phụ (Kafka, Mailpit, Kafka UI) bind `127.0.0.1:` để không lộ ra mạng LAN.
- `depends_on` theo `service_healthy` / `service_completed_successfully`, không chỉ `service_started`, với DB, Kafka init, Keycloak.
- `restart: "no"` khi dev để không tự chạy cùng Docker.
- Không xóa khai báo volume cũ còn dữ liệu.
- Comment đầu file liệt kê địa chỉ, tài khoản demo, biến tùy chọn, lệnh dừng/xóa.

### 19.3. Dockerfile backend (multi-stage, build từ gốc repo)

```dockerfile
# Chạy từ gốc repo: docker build -f order-service/Dockerfile -t myapp/order-service .
FROM eclipse-temurin:23-jdk AS build
WORKDIR /workspace
COPY . .
RUN chmod +x mvnw && ./mvnw -B -pl order-service -am -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /workspace/order-service/target/order-service-0.0.1-SNAPSHOT.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
```

`.dockerignore` loại `**/target`, `**/.idea`, `**/.git`, `**/.env`, `**/.env.*`, `front-end`, `docs`, `infrastructure`, `**/.m2` để context nhỏ và không chép secret.

### 19.4. Script tạo topic

```bash
#!/usr/bin/env bash
set -euo pipefail
topics=(order.paid order.failed order.refunded ticket.issued notification.dlq analytics.dlq)
for topic in "${topics[@]}"; do
  /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka:9092 \
    --create --if-not-exists --topic "$topic" --partitions 3 --replication-factor 1
done
```

### 19.5. Lệnh hằng ngày

```bash
docker compose up -d --build                         # toàn bộ
docker compose -f docker-compose.local.yml up -d     # chỉ hạ tầng, service chạy bằng IDE
docker compose ps
docker compose logs -f order-service
docker compose logs kafka-init
docker compose exec kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka:9092 --describe
docker compose down                                  # giữ dữ liệu
docker compose down -v                               # xóa sạch (realm Keycloak sẽ import lại)
./mvnw clean package                                 # build mọi module (Windows: .\mvnw.cmd)
./mvnw -pl order-service spring-boot:run             # chạy một module
npm --prefix front-end run dev
```

`.claude/launch.json` (nếu dùng Claude Code) khai báo cấu hình `frontend` chạy `npm --prefix front-end run dev -- --port 3000`.

---

## 20. Cấu hình, biến môi trường và secret

- `application.yml` có mặc định chạy được local; mọi giá trị thay đổi theo môi trường là `${ENV:default}`.
- Tên biến chuẩn: `DB_HOST/DB_PORT/DB_NAME/DB_USERNAME/DB_PASSWORD/DB_URL`, `SERVER_PORT`, `SPRING_KAFKA_BOOTSTRAP_SERVERS`, `KEYCLOAK_ISSUER`, `KEYCLOAK_JWK_SET_URI`, `KEYCLOAK_SERVICE_TOKEN_URI`, `<APP>_JWT_AUDIENCE`, `<APP>_ROLE_CLAIM`, `<SVC>_SERVICE_URL`, `<SVC>_SERVICE_CLIENT_ID/SECRET`, `MAIL_HOST/PORT/USERNAME/PASSWORD/SMTP_AUTH/SMTP_STARTTLS/FROM`.
- Thuộc tính riêng của ứng dụng đặt dưới namespace `<app>.` (`myapp.security.*`, `myapp.s2s.*`, `myapp.order.*`). Nhóm lớn dùng class `@ConfigurationProperties(prefix = "myapp.payment")` (`PaymentProperties`), bật bằng `@EnableConfigurationProperties` ở Application.
- `.env.sample` commit (giá trị mẫu/rỗng + chú thích); `.env` thật trong `.gitignore`. Spring đọc `.env` khi chạy IDE qua `spring.config.import: optional:file:.env[.properties]`.
- Secret dev (client secret Keycloak dev) được phép có mặc định trong yml **chỉ** cho local; môi trường thật truyền qua biến/secret manager. Không commit secret provider thật.
- Tính năng phụ thuộc secret ngoài (payment) tự tắt khi chưa cấu hình và trả lỗi rõ (`PAYMENT_PROVIDER_UNAVAILABLE`), không crash khởi động.
- Inject `Clock` (UTC) làm bean; mọi `now` lấy từ `clock.instant()`.

---

## 21. Logging và vận hành

- Không log: token, refresh cookie, mật khẩu, OTP, payload Kafka, QR, ảnh, email đầy đủ khi không cần.
- Log lỗi tích hợp theo loại (`error.getClass().getSimpleName()`, mã HTTP), không theo nội dung body.
- Lỗi lặp (Kafka tắt) chỉ log lần đầu chuyển sang lỗi và lần phục hồi.
- `X-Request-Id` sinh ở Gateway, trả về client, đi xuống service; log theo nó khi truy vết.
- Gateway chỉ mở `/actuator/health` (không chi tiết); service không mở actuator ra ngoài.
- Kafka UI và Mailpit cho dev để xem topic/message/email.
- DLQ có header loại lỗi, giữ payload gốc để đối soát/replay; ghi quy trình replay trong tài liệu vận hành.
- Danh sách đối soát cho ADMIN với các trạng thái "kẹt" (tiền về nhưng đơn đã hết hạn, đơn PAID chưa phát vé...).

---

## 22. Tài liệu dự án

| File | Nội dung | Khi nào cập nhật |
|---|---|---|
| `README.md` | Business process, sơ đồ kiến trúc, bảng component/port, getting started, lệnh hữu ích, mục lục tài liệu | Thêm service/hạ tầng |
| `SKILL.md` | Quy ước kiến trúc và code ngắn gọn (cho người và AI agent đọc trước khi code) | Đổi quy ước |
| `code-templates.md` | Mẫu code từng lớp | Đổi mẫu |
| `services.md` | Từng service: sở hữu gì, endpoint `Method | Path | Quyền | Mục đích`, gọi ai, topic | Thêm endpoint |
| `WORKFLOW.md` | Quy trình trước khi sửa / kiểm tra / chia sẻ | Đổi quy trình |
| `Docker.md`, `docs/local-development.md` | Chạy bằng Docker, chạy bằng IDE | Đổi cách chạy |
| `docs/project-clarifications.md` | Decision log `Cxx` | Mỗi quyết định mới |
| `docs/architecture/` | Kiến trúc tổng, gateway, luồng auth, thiết kế phục hồi tiền | Đổi thiết kế |
| `docs/api/*.yaml` | OpenAPI từng service | Cùng thay đổi API |
| `docs/kafka/` | Hợp đồng message, flow, sample | Cùng thay đổi message |
| `docs/database/<svc>/` | `init.sql`, ERD Mermaid/SVG, mô tả cột | Cùng migration |
| `docs/plans/` | Kế hoạch từng service + bảng "đã đối chiếu với code chưa" | Trước khi code / sau khi đối chiếu |
| `front-end/AGENTS.md` | Quy tắc frontend, hợp đồng backend, checklist UI | Đổi quy tắc UI |
| `<svc>/<SVC>-STATUS.md` (không commit) | Ghi chú trạng thái cá nhân | Tùy người |

Mẫu một mục decision log:

```markdown
## C14 — Idempotency khi tạo đơn
- **Câu hỏi:** Client gửi lại POST /orders do mạng thì xử lý thế nào?
- **Phương án:** (a) không xử lý; (b) Idempotency-Key + hash; (c) dedup theo nội dung trong N phút.
- **Chốt:** (b), ngày 2026-11-22, chủ dự án xác nhận.
- **Ảnh hưởng:** orders thêm idempotency_key, request_hash, UNIQUE(customer_id, idempotency_key); lỗi IDEMPOTENCY_KEY_REUSED (409); frontend sinh key khi bấm "Giữ ghế".
```

Comment trong code trỏ về mã quyết định (`// C14: ...`) và tài liệu (`docs/kafka/events.md §4`).

---

## 23. Workflow, Git và kiểm chứng

### 23.1. Trước khi sửa
1. `git status`, nhánh hiện tại; giữ nguyên thay đổi chưa commit của người khác.
2. Đọc decision log, `SKILL.md`, `services.md`, hợp đồng API/Kafka/schema liên quan.
3. Tách rõ: yêu cầu đã xác nhận / lấy từ tài liệu gốc / đề xuất kỹ thuật. Không coi tài liệu cũ là chức năng đã có.

### 23.2. Thứ tự làm một thay đổi
Decision/câu hỏi → migration → entity → repository/CAS → DTO/mapper → service → controller/client/messaging → Gateway route + quyền → frontend → tài liệu hợp đồng → kiểm chứng.

### 23.3. Kiểm chứng
- Build toàn bộ: `./mvnw clean package`; frontend `npm run lint && npm run build`.
- Chạy luồng thật qua Gateway (Postman/frontend), xem DB, Kafka UI, Mailpit.
- Luồng tiền/kho: gửi song song cùng lúc, gửi lặp cùng `Idempotency-Key`, tắt service đích giữa chừng, tắt Kafka rồi bật lại (outbox phải tự phục hồi), restart consumer (không xử lý trùng).
- Quyền: gọi bằng role sai, user không sở hữu, token hết hạn, token service khác vào `/internal/**`.
- Build thành công không thay cho kiểm tra nghiệp vụ.
- Test tự động: theo quyết định của dự án. EventHub có giai đoạn chủ dự án yêu cầu không giữ test (2026-10-28), sau đó thêm unit test cho `ServiceImpl`, `SecurityConfig`, converter. Khuyến nghị cho dự án mới: tối thiểu test cho SecurityConfig (ma trận quyền), converter JWT, các method CAS/idempotency, `EventDecoder`.

### 23.4. Git
- Commit message: `feat(scope): ...`, `fix(scope): ...`, `docs(scope): ...`, `chore(scope): ...`; scope là tên service hoặc `infra`, `frontend`.
- Mỗi thay đổi tập trung một mục kiểm tra được; migration và hợp đồng đi cùng code.
- Không force-push nhánh dùng chung; không commit `.env`, token, mật khẩu.
- Mô tả PR: vấn đề, kết quả, cách kiểm tra, phụ thuộc còn mở.
- Chính sách nhánh (làm thẳng main hay qua PR) do chủ repo chốt và ghi vào `WORKFLOW.md`. MeetMate đã chốt ở [WORKFLOW.md](WORKFLOW.md).

---

## 24. Checklist

### 24.1. Thêm một service mới
- [ ] Thêm `<module>` vào POM gốc; POM service kế thừa parent.
- [ ] Cây package chuẩn (mục 8.1); `Application` có `@EnableScheduling` nếu cần.
- [ ] `common/`: `BusinessRole`, `Actor` (+ `ServiceCaller` nếu có `/internal`), `ErrorCode`, `ErrorResponse`.
- [ ] `exception/`: `BusinessException`, `GlobalExceptionHandler`.
- [ ] `config/SecurityConfig` + converter; `anyRequest().denyAll()`; entry point/denied handler trả `ErrorResponse`.
- [ ] `application.yml` theo mẫu 9.4; `ddl-auto: validate`, `open-in-view: false`, UTC, UUID CHAR.
- [ ] `db/migration/V1__init.sql`.
- [ ] Client Keycloak riêng nếu service gọi `/internal/**` của service khác; thêm vào map `azp` của service đích.
- [ ] `Dockerfile`; service + DB trong compose; cổng host kế tiếp; biến môi trường.
- [ ] Route + luật quyền ở Gateway.
- [ ] `README.md`, `services.md`, `docs/api/<svc>-openapi.yaml`, `docs/database/<svc>/`.

### 24.2. Thêm một endpoint
- [ ] OpenAPI cập nhật trước.
- [ ] Request/Response record + validation.
- [ ] Service interface + impl: role, sở hữu, trạng thái, transaction đúng chỗ.
- [ ] Controller có Javadoc `METHOD /path` + `Mục đích:`; status code đúng quy ước.
- [ ] `SecurityConfig` service: method + path + role.
- [ ] Gateway: predicate route + luật quyền.
- [ ] `ErrorCode` mới (nếu có) + câu tiếng Việt ở `front-end/src/lib/api/errors.ts`.
- [ ] `endpoints.ts`, `types/api.ts`, adapter, hook ở frontend.
- [ ] `services.md`.

### 24.3. Thêm một Kafka message
- [ ] Mô tả trong `docs/kafka/events.md` (producer, consumer, key, payload, điều kiện phát) + sample JSON.
- [ ] Topic trong `init-topics.sh`.
- [ ] Producer: `outbox.append(...)` trong transaction của transition, chỉ bên thắng CAS.
- [ ] Consumer: record implements `BusinessEvent` + validation; case trong consumer; handler `@Transactional` có claim; lỗi hợp đồng ném `InvalidEventException`.
- [ ] `group-id` riêng, DLQ, `missing-topics-fatal: true`.
- [ ] Kiểm: gửi lặp, payload sai, Kafka tắt/bật.

### 24.4. Thêm/đổi bảng
- [ ] Migration `V<n+1>__<mô tả>.sql`, không sửa file cũ.
- [ ] UUID `CHAR(36)`, tiền `DECIMAL(14,2)`, thời gian UTC, enum VARCHAR + CHECK.
- [ ] UNIQUE/CHECK cho invariant; index cho query/scheduler.
- [ ] Không FK sang bảng service khác.
- [ ] Entity khớp (`validate` phải qua); quan hệ cần cho DTO được fetch trong query.
- [ ] `docs/database/<svc>/init.sql` + ERD đồng bộ.

### 24.5. Review trước khi merge
- [ ] Không lấy userId/role/giá từ request.
- [ ] Không gọi HTTP/SMTP trong transaction; không gọi `this.method()` mong có transaction mới.
- [ ] Mọi API ghi có tiền/kho idempotent.
- [ ] Không log dữ liệu nhạy cảm.
- [ ] Lỗi trả `ErrorResponse`, không lộ stacktrace.
- [ ] Tài liệu hợp đồng đã cập nhật.
- [ ] Build backend + lint/build frontend qua; đã chạy thử luồng.

---

## 25. Anti-pattern cần tránh

| Không làm | Làm thay |
|---|---|
| Đọc `X-User-Id` / `userId` từ body | `@AuthenticationPrincipal Actor` từ JWT |
| Một module `common` dùng chung mọi service | Mỗi service bản riêng của Actor/ErrorCode/BaseEntity |
| JOIN/FK sang DB service khác, `@ManyToOne` tới entity service khác | UUID mềm + REST nội bộ |
| Gateway route `/api/v1/**` cho cả service | Liệt kê path có thật |
| Quên `denyAll()` cuối chain | Luôn deny mặc định |
| Tự ký JWT, lưu mật khẩu/refresh token trong DB nghiệp vụ | IdP cấp token, Auth facade, cookie HttpOnly |
| Lưu access token vào `localStorage` | Chỉ trong bộ nhớ; refresh bằng cookie |
| `kafkaTemplate.send()` trong `@Transactional` rồi coi là cùng transaction | Outbox |
| `@TransactionalEventListener(AFTER_COMMIT)` để gửi Kafka quan trọng | Outbox (AFTER_COMMIT không chống mất message khi crash) |
| `existsById(messageId)` rồi mới xử lý | INSERT claim có UNIQUE cùng transaction |
| Catch mọi exception trong consumer rồi ACK | Chỉ bỏ qua đúng duplicate; còn lại để error handler retry/DLQ |
| Đọc số lượng lên Java, trừ, rồi save | UPDATE có điều kiện / khóa hàng |
| Khóa nhiều hàng theo thứ tự tùy ý | Khóa theo thứ tự ID |
| Gọi HTTP khi đang giữ lock DB | Commit trước, gọi sau (hoặc gọi trước, ghi sau với bù trừ) |
| Sinh ID mới khi retry reserve sau timeout | ID sinh trước, retry cùng ID |
| Timeout coi như "hết hàng" | `*_SERVICE_UNAVAILABLE` 503 |
| `double` cho tiền, `LocalDateTime` không rõ múi giờ | `BigDecimal`, `Instant` UTC |
| MySQL `ENUM`, enum ORDINAL | VARCHAR + CHECK, `EnumType.STRING` |
| Sửa migration đã chạy, dựa vào `ddl-auto: update` | Migration mới, `validate` |
| `open-in-view: true` để né lazy loading | `@EntityGraph`/`join fetch` |
| Trả entity từ controller | DTO record |
| DTO bọc trang tự chế | `Page<Dto>` + `serialization-mode: via-dto` |
| Frontend hiển thị `message` của backend | Map theo `code` |
| Frontend tự tính tổng tiền gửi lên | Server tính, client hiển thị |
| Trang return của provider tin tham số URL | Gửi lên server kiểm chữ ký |
| CORS `*` kèm credentials | Liệt kê origin |
| Hardcode URL backend ở frontend | `NEXT_PUBLIC_API_BASE_URL` |
| Viết tài liệu kế hoạch rồi coi là đã làm | Bảng trạng thái "đã đối chiếu với code" |
