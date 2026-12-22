package vn.meetmate.auth.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import vn.meetmate.auth.common.ErrorCode;
import vn.meetmate.auth.exception.BusinessException;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * auth-service là facade của Keycloak (mục 12.2 COMMON-ARCHITECTURE, C08). Token endpoint gọi bằng client confidential
 * meetmate-auth-service; Admin REST API gọi bằng service account của cùng client (quyền manage-users, view-users).
 * Keycloak từ chối grant thì ném {@link GrantRejectedException}; lỗi mạng, 5xx, lỗi cấu hình thành
 * IDENTITY_PROVIDER_UNAVAILABLE. Không gọi khi đang giữ transaction. Không log mật khẩu, token, email (P13).
 */
@Component
public class KeycloakClient {
    private static final Logger log = LoggerFactory.getLogger(KeycloakClient.class);
    /** Ký tự validator person-name-prohibited-characters của user profile Keycloak không nhận ở firstName, lastName. */
    private static final Pattern PROHIBITED_NAME_CHARS = Pattern.compile("[<>&\"$%!#?§;*~/\\\\|^=\\[\\]{}()\\p{Cntrl}]");

    private final RestClient openId;
    private final RestClient admin;
    private final ObjectMapper mapper;
    private final String clientId;
    private final String clientSecret;

    public KeycloakClient(@Qualifier("keycloakOpenIdClient") RestClient openId,
                          @Qualifier("keycloakAdminClient") RestClient admin, ObjectMapper mapper,
                          @Value("${meetmate.s2s.client-id}") String clientId,
                          @Value("${meetmate.s2s.client-secret}") String clientSecret) {
        this.openId = openId;
        this.admin = admin;
        this.mapper = mapper;
        this.clientId = clientId;
        this.clientSecret = clientSecret;
    }

    /** Password grant (UC-AUTH-02 bước 3). Sai mật khẩu, tài khoản bị khóa hay khóa tạm đều là invalid_grant. */
    public TokenSet passwordGrant(String email, String password) {
        MultiValueMap<String, String> form = clientForm("password");
        form.add("username", email);
        form.add("password", password);
        return token(form);
    }

    /** Refresh grant. Realm bật revokeRefreshToken, nên mỗi lần làm mới có refresh token mới (BR-AUTH-06). */
    public TokenSet refreshGrant(String refreshToken) {
        MultiValueMap<String, String> form = clientForm("refresh_token");
        form.add("refresh_token", refreshToken);
        return token(form);
    }

    /**
     * Kết thúc phiên Keycloak của refresh token. Keycloak từ chối token (hết hạn, phiên đã kết thúc) thì coi như đã
     * đăng xuất. Chỉ lỗi mạng và 5xx mới là IDENTITY_PROVIDER_UNAVAILABLE.
     */
    public void logout(String refreshToken) {
        MultiValueMap<String, String> form = credentials();
        form.add("refresh_token", refreshToken);
        try {
            openId.post().uri("/logout").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form).retrieve().toBodilessEntity();
        } catch (RestClientResponseException error) {
            if (error.getStatusCode().is4xxClientError()) {
                OAuthError oauth = oauthError(error);
                if (oauth == null || !"invalid_grant".equals(oauth.error())) {
                    log.warn("Keycloak logout returned {} {}", error.getStatusCode().value(),
                            oauth == null ? "" : oauth.error());
                }
                return;
            }
            log.warn("Keycloak logout returned {}", error.getStatusCode().value());
            throw unavailable();
        } catch (RestClientException error) {
            log.warn("Keycloak logout unavailable: {}", error.getClass().getSimpleName());
            throw unavailable();
        }
    }

    /** Như {@link #logout}, bỏ qua lỗi: dùng khi kết thúc phiên chỉ là bước dọn dẹp. */
    public void logoutQuietly(String refreshToken) {
        try {
            logout(refreshToken);
        } catch (BusinessException ignored) {
            // Đã ghi log trong logout; phiên Keycloak tự hết theo thời hạn.
        }
    }

    /** Trạng thái brute force detection của user (C15 V03). */
    public BruteForceStatus bruteForceStatus(UUID userId) {
        BruteForceStatus status = admin("attack-detection", () -> admin.get()
                .uri("/attack-detection/brute-force/users/{userId}", userId).retrieve().body(BruteForceStatus.class));
        if (status == null) {
            log.warn("Keycloak attack-detection returned an empty body");
            throw unavailable();
        }
        return status;
    }

    /**
     * Tạo user đã xác minh email, kèm mật khẩu (UC-AUTH-01 bước 7). Trả sub của user. Email đã có thì
     * EMAIL_ALREADY_REGISTERED; Keycloak từ chối mật khẩu theo chính sách của realm thì WEAK_PASSWORD.
     * firstName, lastName chỉ để user profile của Keycloak đủ trường bắt buộc (không có thì direct grant bị chặn bởi
     * VERIFY_PROFILE); tên hiển thị thật nằm ở user_profiles.
     */
    public UUID createUser(String email, String fullName, String password) {
        PersonName name = personName(fullName);
        Map<String, Object> user = new LinkedHashMap<>();
        user.put("username", email);
        user.put("email", email);
        user.put("emailVerified", true);
        user.put("enabled", true);
        user.put("firstName", name.firstName());
        user.put("lastName", name.lastName());
        user.put("credentials", List.of(Map.of("type", "password", "value", password, "temporary", false)));
        ResponseEntity<Void> created;
        try {
            created = admin.post().uri("/users").contentType(MediaType.APPLICATION_JSON).body(user)
                    .retrieve().toBodilessEntity();
        } catch (RestClientResponseException error) {
            if (error.getStatusCode().value() == HttpStatus.CONFLICT.value()) {
                throw new BusinessException(ErrorCode.EMAIL_ALREADY_REGISTERED, "Email already registered");
            }
            if (error.getStatusCode().value() == HttpStatus.BAD_REQUEST.value()
                    && error.getResponseBodyAsString().toLowerCase(Locale.ROOT).contains("password")) {
                throw new BusinessException(ErrorCode.WEAK_PASSWORD, "Password does not meet the policy");
            }
            log.warn("Keycloak admin create-user returned {}", error.getStatusCode().value());
            throw unavailable();
        } catch (RestClientException | IllegalStateException error) {
            log.warn("Keycloak admin create-user unavailable: {}", error.getClass().getSimpleName());
            throw unavailable();
        }
        URI location = created.getHeaders().getLocation();
        try {
            String path = location.getPath();
            return UUID.fromString(path.substring(path.lastIndexOf('/') + 1));
        } catch (RuntimeException unreadable) {
            log.error("Keycloak admin create-user returned no usable Location header");
            throw unavailable();
        }
    }

    /** Gán realm role (USER khi đăng ký). Role mặc định của realm không gồm USER. */
    public void assignRealmRole(UUID userId, String roleName) {
        RealmRole role = admin("realm-role", () -> admin.get().uri("/roles/{name}", roleName)
                .retrieve().body(RealmRole.class));
        if (role == null || blank(role.id())) {
            log.warn("Keycloak admin realm-role returned an empty body");
            throw unavailable();
        }
        admin("role-mapping", () -> admin.post().uri("/users/{userId}/role-mappings/realm", userId)
                .contentType(MediaType.APPLICATION_JSON).body(List.of(role)).retrieve().toBodilessEntity());
    }

    /**
     * Xóa user vừa tạo khi các bước sau đó lỗi (UC-AUTH-01 E7: không để tài khoản Keycloak thiếu hồ sơ). Không ném lỗi;
     * xóa không được thì ghi log userId để dọn tay.
     */
    public void deleteUserQuietly(UUID userId) {
        try {
            admin.delete().uri("/users/{userId}", userId).retrieve().toBodilessEntity();
        } catch (RestClientResponseException error) {
            if (error.getStatusCode().value() != HttpStatus.NOT_FOUND.value()) {
                log.error("Keycloak user {} could not be deleted after a failed registration: {}", userId,
                        error.getStatusCode().value());
            }
        } catch (RestClientException | IllegalStateException error) {
            log.error("Keycloak user {} could not be deleted after a failed registration: {}", userId,
                    error.getClass().getSimpleName());
        }
    }

    /**
     * Đặt mật khẩu mới (UC-AUTH-04 bước 6, UC-AUTH-05 A1). Keycloak từ chối theo chính sách mật khẩu của realm thì
     * WEAK_PASSWORD.
     */
    public void resetPassword(UUID userId, String password) {
        Map<String, Object> credential = Map.of("type", "password", "value", password, "temporary", false);
        try {
            admin.put().uri("/users/{userId}/reset-password", userId).contentType(MediaType.APPLICATION_JSON)
                    .body(credential).retrieve().toBodilessEntity();
        } catch (RestClientResponseException error) {
            if (error.getStatusCode().value() == HttpStatus.BAD_REQUEST.value()
                    && error.getResponseBodyAsString().toLowerCase(Locale.ROOT).contains("password")) {
                throw new BusinessException(ErrorCode.WEAK_PASSWORD, "Password does not meet the policy");
            }
            log.warn("Keycloak admin reset-password returned {}", error.getStatusCode().value());
            throw unavailable();
        } catch (RestClientException | IllegalStateException error) {
            log.warn("Keycloak admin reset-password unavailable: {}", error.getClass().getSimpleName());
            throw unavailable();
        }
    }

    /** Thu hồi mọi phiên của user (UC-AUTH-04 hậu điều kiện). */
    public void logoutAllSessions(UUID userId) {
        admin("logout-user", () -> admin.post().uri("/users/{userId}/logout", userId).retrieve().toBodilessEntity());
    }

    /**
     * Thu hồi mọi phiên của user trừ keepSessionId (UC-AUTH-05 A1: giữ phiên hiện tại). keepSessionId null thì thu
     * hồi tất cả.
     */
    public void logoutOtherSessions(UUID userId, String keepSessionId) {
        UserSession[] sessions = admin("user-sessions", () -> admin.get().uri("/users/{userId}/sessions", userId)
                .retrieve().body(UserSession[].class));
        if (sessions == null) {
            return;
        }
        for (UserSession session : sessions) {
            if (session.id() != null && !session.id().equals(keepSessionId)) {
                admin("delete-session", () -> admin.delete().uri("/sessions/{sessionId}", session.id())
                        .retrieve().toBodilessEntity());
            }
        }
    }

    /** Gỡ khóa tạm do đăng nhập sai nhiều lần (V03). */
    public void clearLoginFailures(UUID userId) {
        admin("clear-brute-force", () -> admin.delete().uri("/attack-detection/brute-force/users/{userId}", userId)
                .retrieve().toBodilessEntity());
    }

    /**
     * Bật hoặc tắt tài khoản (UC-ADM-01 bước 4, A1). PUT /users/{id} chỉ với trường enabled, các trường khác giữ nguyên.
     * Tắt tài khoản không tự kết thúc phiên: gọi thêm {@link #logoutAllSessions}.
     */
    public void setEnabled(UUID userId, boolean enabled) {
        admin("update-user", () -> admin.put().uri("/users/{userId}", userId).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("enabled", enabled)).retrieve().toBodilessEntity());
    }

    /** Như {@link #setEnabled}, bỏ qua lỗi: dùng để bù trừ khi ghi DB sau đó thất bại. */
    public void setEnabledQuietly(UUID userId, boolean enabled) {
        try {
            setEnabled(userId, enabled);
        } catch (BusinessException ignored) {
            log.error("Keycloak user {} could not be set enabled={} after a failed database update", userId, enabled);
        }
    }

    /** Realm role USER, ADMIN gán trực tiếp cho user; role khác (default-roles-...) bị bỏ. */
    public List<String> realmRoles(UUID userId) {
        RealmRole[] roles = admin("user-role-mappings", () -> admin.get()
                .uri("/users/{userId}/role-mappings/realm", userId).retrieve().body(RealmRole[].class));
        if (roles == null) {
            return List.of();
        }
        List<String> names = new java.util.ArrayList<>();
        for (String known : List.of("USER", "ADMIN")) {
            for (RealmRole role : roles) {
                if (known.equals(role.name())) {
                    names.add(known);
                    break;
                }
            }
        }
        return names;
    }

    /**
     * Họ tên tiếng Việt viết họ trước: từ cuối là firstName, phần còn lại là lastName. Bỏ ký tự Keycloak không nhận;
     * họ tên chỉ một từ thì dùng cho cả hai trường.
     */
    static PersonName personName(String fullName) {
        String cleaned = PROHIBITED_NAME_CHARS.matcher(fullName).replaceAll(" ").strip().replaceAll("\\s+", " ");
        if (cleaned.isEmpty()) {
            return new PersonName("MeetMate", "MeetMate");
        }
        int lastSpace = cleaned.lastIndexOf(' ');
        if (lastSpace < 0) {
            return new PersonName(cleaned, cleaned);
        }
        return new PersonName(cleaned.substring(lastSpace + 1), cleaned.substring(0, lastSpace));
    }

    private MultiValueMap<String, String> clientForm(String grantType) {
        MultiValueMap<String, String> form = credentials();
        form.add("grant_type", grantType);
        return form;
    }

    private MultiValueMap<String, String> credentials() {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("client_id", clientId);
        form.add("client_secret", clientSecret);
        return form;
    }

    private TokenSet token(MultiValueMap<String, String> form) {
        TokenSet tokens;
        try {
            tokens = openId.post().uri("/token").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form).retrieve().body(TokenSet.class);
        } catch (RestClientResponseException error) {
            OAuthError oauth = oauthError(error);
            if (oauth != null && "invalid_grant".equals(oauth.error())) {
                throw new GrantRejectedException(oauth.description());
            }
            // invalid_client, unauthorized_client là lỗi cấu hình realm hoặc secret: ghi log để sửa.
            log.warn("Keycloak token endpoint returned {} {}", error.getStatusCode().value(),
                    oauth == null ? "" : oauth.error());
            throw unavailable();
        } catch (RestClientException error) {
            log.warn("Keycloak token endpoint unavailable: {}", error.getClass().getSimpleName());
            throw unavailable();
        }
        if (tokens == null || blank(tokens.accessToken()) || blank(tokens.refreshToken()) || tokens.expiresIn() <= 0) {
            // Không ghi body vì có token.
            log.warn("Keycloak token endpoint returned an invalid body");
            throw unavailable();
        }
        return tokens;
    }

    private <T> T admin(String operation, Supplier<T> request) {
        try {
            return request.get();
        } catch (RestClientResponseException error) {
            log.warn("Keycloak admin {} returned {}", operation, error.getStatusCode().value());
            throw unavailable();
        } catch (RestClientException | IllegalStateException error) {
            // IllegalStateException: ServiceTokenProvider không lấy được token service account.
            log.warn("Keycloak admin {} unavailable: {}", operation, error.getClass().getSimpleName());
            throw unavailable();
        }
    }

    private OAuthError oauthError(RestClientResponseException error) {
        try {
            return mapper.readValue(error.getResponseBodyAsByteArray(), OAuthError.class);
        } catch (Exception unreadable) {
            return null;
        }
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static BusinessException unavailable() {
        return new BusinessException(ErrorCode.IDENTITY_PROVIDER_UNAVAILABLE, "Identity provider unavailable");
    }

    /** Response của token endpoint. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TokenSet(@JsonProperty("access_token") String accessToken,
                           @JsonProperty("expires_in") long expiresIn,
                           @JsonProperty("refresh_token") String refreshToken,
                           @JsonProperty("refresh_expires_in") long refreshExpiresIn) {
        @Override
        public String toString() {
            return "TokenSet[expiresIn=" + expiresIn + ", refreshExpiresIn=" + refreshExpiresIn + "]";
        }
    }

    record PersonName(String firstName, String lastName) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record UserSession(@JsonProperty("id") String id) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record RealmRole(@JsonProperty("id") String id, @JsonProperty("name") String name) {
    }

    /** disabled là đang bị khóa tạm; lastFailure tính bằng mili giây epoch. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record BruteForceStatus(boolean disabled, long lastFailure) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record OAuthError(@JsonProperty("error") String error,
                              @JsonProperty("error_description") String description) {
    }
}
