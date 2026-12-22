package vn.meetmate.gateway;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.http.server.PathContainer;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;
import org.yaml.snakeyaml.Yaml;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.mockJwt;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.springSecurity;

/**
 * Đối chiếu Gateway với bảng "Route ở Gateway" trong docs/api/README.md: path nào tới service nào, path nào cần
 * đăng nhập, cần ADMIN hay bị chặn. Mỗi service thay bằng một server giả trả tên service và vài header nó nhận được.
 */
@SpringBootTest
class GatewayRouteSecurityTest {
    private static final String[] SERVICES = {"auth", "team", "meeting", "task", "focus", "notification", "ai"};
    private static final Map<String, DisposableServer> STUBS = new LinkedHashMap<>();
    /** CORS cần URL đầy đủ để so Origin với host của request; path tương đối bị coi là origin sai định dạng. */
    private static final String GATEWAY = "http://localhost:8080";

    static {
        for (String name : SERVICES) {
            STUBS.put(name, HttpServer.create().host("localhost").port(0)
                    .handle((req, res) -> res
                            .header("X-Stub", name)
                            .header("X-Seen-Request-Id", Objects.toString(req.requestHeaders().get("X-Request-Id"), ""))
                            .header("X-Seen-User-Id", Objects.toString(req.requestHeaders().get("X-User-Id"), ""))
                            .sendString(Mono.just(name)))
                    .bindNow());
        }
    }

    @DynamicPropertySource
    static void serviceUris(DynamicPropertyRegistry registry) {
        STUBS.forEach((name, server) -> {
            String key = name.toUpperCase() + "_SERVICE_URI";
            registry.add(key, () -> "http://localhost:" + server.port());
        });
        // WebSocket route: test chỉ gửi GET thường để kiểm quyền handshake, nên trỏ về server HTTP giả.
        registry.add("AI_WS_URI", () -> "http://localhost:" + STUBS.get("ai").port());
        registry.add("NOTIFICATION_WS_URI", () -> "http://localhost:" + STUBS.get("notification").port());
    }

    @AfterAll
    static void stopStubs() {
        STUBS.values().forEach(DisposableServer::disposeNow);
    }

    @Autowired
    ApplicationContext context;

    @Autowired
    RouteLocator routeLocator;

    WebTestClient client;

    @BeforeEach
    void setUp() {
        client = WebTestClient.bindToApplicationContext(context).apply(springSecurity()).configureClient().build();
    }

    private static SecurityMockServerConfigurers.JwtMutator as(String role) {
        return mockJwt().jwt(jwt -> jwt.subject("11111111-1111-1111-1111-111111111111"))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }

    @ParameterizedTest(name = "{0} {1} -> {2}")
    @CsvSource({
            "GET, /api/v1/me, auth",
            "PATCH, /api/v1/me, auth",
            "PUT, /api/v1/me/avatar, auth",
            "GET, /api/v1/teams, team",
            "POST, /api/v1/teams/join, team",
            "GET, /api/v1/teams/t1/settings, team",
            "PUT, /api/v1/teams/t1/members/u1/role, team",
            "GET, /api/v1/team-invitations/me, team",
            "GET, /api/v1/meetings, meeting",
            "POST, /api/v1/meetings/imports, meeting",
            "GET, /api/v1/meetings/m1/minutes/versions, meeting",
            "GET, /api/v1/transcripts/m1/segments, ai",
            "GET, /api/v1/transcripts/search, ai",
            "POST, /api/v1/transcripts/m1/questions, ai",
            "POST, /api/v1/recordings/uploads, ai",
            "PUT, /api/v1/recordings/uploads/u1/parts/1, ai",
            "GET, /api/v1/ai/llm-modes, ai",
            "GET, /api/v1/tasks/me, task",
            "POST, /api/v1/tasks/suggestions/review, task",
            "GET, /api/v1/focus/app-catalog, focus",
            "POST, /api/v1/focus/sessions/s1/warnings, focus",
            "GET, /api/v1/notifications/unread-count, notification",
    })
    void userRoutesToOwningService(String method, String path, String service) {
        client.mutateWith(as("USER")).method(HttpMethod.valueOf(method)).uri(path).exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("X-Stub", service);
    }

    @ParameterizedTest(name = "{0} {1} -> {2}")
    @CsvSource({
            "GET, /api/v1/admin/users, auth",
            "POST, /api/v1/admin/users/u1/disable, auth",
            "GET, /api/v1/admin/users/stats, auth",
            "GET, /api/v1/admin/teams/stats, team",
            "GET, /api/v1/admin/meetings/stats, meeting",
            "PUT, /api/v1/admin/ai/settings, ai",
            "POST, /api/v1/admin/ai/settings/test, ai",
            "GET, /api/v1/admin/tasks/stats, task",
            "DELETE, /api/v1/admin/focus/app-catalog/items/k1, focus",
    })
    void adminRoutesNeedAdmin(String method, String path, String service) {
        client.mutateWith(as("ADMIN")).method(HttpMethod.valueOf(method)).uri(path).exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("X-Stub", service);
        client.mutateWith(as("USER")).method(HttpMethod.valueOf(method)).uri(path).exchange()
                .expectStatus().isForbidden()
                .expectBody().jsonPath("$.code").isEqualTo("FORBIDDEN");
        client.method(HttpMethod.valueOf(method)).uri(path).exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void adminCanUseUserRoutes() {
        client.mutateWith(as("ADMIN")).get().uri("/api/v1/meetings").exchange()
                .expectStatus().isOk().expectHeader().valueEquals("X-Stub", "meeting");
    }

    @ParameterizedTest(name = "POST {0} không cần đăng nhập")
    @CsvSource({"/api/v1/auth/register/otp", "/api/v1/auth/desktop/login", "/api/v1/auth/desktop/refresh",
            "/api/v1/auth/desktop/logout", "/api/v1/auth/password/reset"})
    void authEndpointsArePublic(String path) {
        client.post().uri(path).exchange()
                .expectStatus().isOk().expectHeader().valueEquals("X-Stub", "auth");
    }

    @Test
    void onlyPostIsPublicUnderAuth() {
        client.get().uri("/api/v1/auth/desktop/login").exchange().expectStatus().isUnauthorized();
    }

    @ParameterizedTest(name = "GET {0} -> {1}")
    @CsvSource({"/ws/audio, ai", "/ws/realtime, notification"})
    void websocketHandshakeIsPublic(String path, String service) {
        client.get().uri(path).exchange()
                .expectStatus().isOk().expectHeader().valueEquals("X-Stub", service);
    }

    @ParameterizedTest(name = "chưa đăng nhập gọi {0} bị 401")
    @CsvSource({"/api/v1/me", "/api/v1/teams", "/api/v1/meetings", "/api/v1/tasks/me", "/api/v1/notifications",
            "/api/v1/focus/me/meetings", "/api/v1/transcripts/search"})
    void userRoutesNeedLogin(String path) {
        client.get().uri(path).exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().valueEquals("WWW-Authenticate", "Bearer")
                .expectBody().jsonPath("$.code").isEqualTo("UNAUTHORIZED");
    }

    @ParameterizedTest(name = "{0} bị chặn")
    @CsvSource({"/internal/users/batch", "/internal/teams/t1/members", "/api/v1/khong-co", "/actuator/env",
            "/ws/khac"})
    void unknownAndInternalPathsAreDenied(String path) {
        client.mutateWith(as("ADMIN")).get().uri(path).exchange().expectStatus().isForbidden();
        client.get().uri(path).exchange().expectStatus().isUnauthorized();
    }

    @Test
    void tokenWithoutBusinessRoleIsForbidden() {
        client.mutateWith(mockJwt()).get().uri("/api/v1/me").exchange().expectStatus().isForbidden();
    }

    @Test
    void healthIsPublic() {
        client.get().uri("/actuator/health").exchange().expectStatus().isOk();
    }

    @Test
    void requestIdIsGeneratedAndIdentityHeadersAreStripped() {
        client.mutateWith(as("USER")).get().uri("/api/v1/me")
                .header("X-Request-Id", "client-chosen")
                .header("X-User-Id", "attacker")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().value("X-Request-Id", id -> assertThat(id).isNotEqualTo("client-chosen").isNotBlank())
                .expectHeader().valueEquals("X-Seen-User-Id", "")
                .expectHeader().value("X-Seen-Request-Id", seen -> assertThat(seen).isNotEqualTo("client-chosen").isNotBlank());
    }

    @Test
    void corsPreflightAllowsHeadersFromOpenApi() {
        client.options().uri(GATEWAY + "/api/v1/focus/app-catalog")
                .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization,if-none-match,idempotency-key,x-client-version")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:5173");
    }

    @Test
    void corsExposesEtagAndRequestId() {
        client.mutateWith(as("USER")).get().uri(GATEWAY + "/api/v1/focus/app-catalog")
                .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().value(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS,
                        exposed -> assertThat(exposed).contains("ETag", "X-Request-Id", "Date"));
    }

    @Test
    void corsRejectsUnknownOrigin() {
        client.options().uri(GATEWAY + "/api/v1/meetings")
                .header(HttpHeaders.ORIGIN, "http://evil.example")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                .exchange()
                .expectStatus().isForbidden();
    }

    /** Một operation công khai trong docs/api; path là mẫu có {id}. */
    record Operation(String service, HttpMethod method, String template) {
        String path() {
            return template.replaceAll("\\{[^}]+}", "x1");
        }

        boolean matches(HttpMethod other, String path) {
            PathPattern pattern = PathPatternParser.defaultInstance.parse(template);
            return method.equals(other) && pattern.matches(PathContainer.parsePath(path));
        }

        boolean isPublic() {
            return template.startsWith("/api/v1/auth/") || template.startsWith("/ws/");
        }

        boolean isAdmin() {
            return template.startsWith("/api/v1/admin/");
        }
    }

    /** Đọc thẳng 7 file OpenAPI, nên thêm endpoint vào hợp đồng mà quên SecurityConfig thì test đỏ. */
    static List<Operation> contract() throws IOException {
        List<Operation> operations = new ArrayList<>();
        for (String service : SERVICES) {
            try (Reader reader = Files.newBufferedReader(Path.of("..", "docs", "api", service + "-service-openapi.yaml"))) {
                Map<String, Object> document = new Yaml().load(reader);
                @SuppressWarnings("unchecked")
                Map<String, Map<String, Object>> paths = (Map<String, Map<String, Object>>) document.get("paths");
                paths.forEach((template, item) -> item.keySet().stream()
                        .filter(key -> List.of("get", "post", "put", "patch", "delete").contains(key))
                        .filter(key -> !template.startsWith("/internal/"))
                        .forEach(key -> operations.add(
                                new Operation(service, HttpMethod.valueOf(key.toUpperCase()), template))));
            }
        }
        return operations;
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("contract")
    void everyOpenApiOperationIsRoutedWithItsRole(Operation operation) {
        if (operation.isPublic()) {
            client.method(operation.method()).uri(operation.path()).exchange()
                    .expectStatus().isOk().expectHeader().valueEquals("X-Stub", operation.service());
            return;
        }
        client.mutateWith(as(operation.isAdmin() ? "ADMIN" : "USER")).method(operation.method()).uri(operation.path())
                .exchange().expectStatus().isOk().expectHeader().valueEquals("X-Stub", operation.service());
        client.method(operation.method()).uri(operation.path()).exchange().expectStatus().isUnauthorized();
        if (operation.isAdmin()) {
            client.mutateWith(as("USER")).method(operation.method()).uri(operation.path()).exchange()
                    .expectStatus().isForbidden();
        }
    }

    @Test
    void methodsOutsideOpenApiAreDenied() throws IOException {
        List<Operation> operations = contract();
        int checked = 0;
        for (String path : operations.stream().map(Operation::path).distinct().toList()) {
            for (HttpMethod method : List.of(HttpMethod.GET, HttpMethod.POST, HttpMethod.PUT, HttpMethod.PATCH,
                    HttpMethod.DELETE)) {
                if (operations.stream().noneMatch(operation -> operation.matches(method, path))) {
                    client.mutateWith(as("ADMIN")).method(method).uri(path).exchange().expectStatus().isForbidden();
                    checked++;
                }
            }
        }
        assertThat(checked).isPositive();
    }

    @ParameterizedTest(name = "{0} {1} không có trong hợp đồng")
    @CsvSource({"GET, /api/v1/meetings/m1/khong-co", "GET, /api/v1/admin/khong-co", "POST, /api/v1/teams/t1/x/y",
            "GET, /api/v1/recordings/r1"})
    void unknownPathsUnderKnownPrefixesAreDenied(String method, String path) {
        client.mutateWith(as("ADMIN")).method(HttpMethod.valueOf(method)).uri(path).exchange()
                .expectStatus().isForbidden()
                .expectBody().jsonPath("$.code").isEqualTo("FORBIDDEN");
    }

    /** Bản desktop đóng gói mở WebSocket từ file:// gửi "Origin: file://". */
    @ParameterizedTest(name = "{0}")
    @CsvSource({"/ws/audio, ai", "/ws/realtime, notification"})
    void packagedDesktopOriginCanOpenWebSocket(String path, String service) {
        client.get().uri(GATEWAY + path).header(HttpHeaders.ORIGIN, "file://").exchange()
                .expectStatus().isOk().expectHeader().valueEquals("X-Stub", service);
        client.get().uri(GATEWAY + path).header(HttpHeaders.ORIGIN, "null").exchange()
                .expectStatus().isForbidden();
    }

    /** Upload file ghi âm, nghe lại đoạn audio, hỏi đáp và thử cấu hình LLM đi route timeout dài (docs/api/README.md). */
    @ParameterizedTest(name = "{0} {1} -> {2}")
    @CsvSource({
            "POST, /api/v1/recordings/uploads, ai-service-long",
            "PUT, /api/v1/recordings/uploads/u1/parts/3, ai-service-long",
            "POST, /api/v1/transcripts/m1/questions, ai-service-long",
            "POST, /api/v1/admin/ai/settings/test, ai-service-long",
            "GET, /api/v1/transcripts/m1/segments/s1/audio, ai-service-long",
            "GET, /api/v1/transcripts/m1/segments, ai-service",
            "GET, /api/v1/admin/ai/settings, ai-service",
    })
    void slowAiCallsUseLongTimeoutRoute(String method, String path, String routeId) {
        Route route = firstMatchingRoute(HttpMethod.valueOf(method), path);
        assertThat(route.getId()).isEqualTo(routeId);
        if (routeId.equals("ai-service-long")) {
            assertThat(route.getMetadata()).containsEntry("response-timeout", 120000);
        }
    }

    private Route firstMatchingRoute(HttpMethod method, String path) {
        return Flux.from(routeLocator.getRoutes())
                .concatMap(route -> Mono.from(route.getPredicate()
                                .apply(MockServerWebExchange.from(MockServerHttpRequest.method(method, path))))
                        .filter(Boolean::booleanValue).map(matched -> route))
                .blockFirst();
    }
}
