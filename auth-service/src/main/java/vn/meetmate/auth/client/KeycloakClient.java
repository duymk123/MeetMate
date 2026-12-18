package vn.meetmate.auth.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import vn.meetmate.auth.common.ErrorCode;
import vn.meetmate.auth.exception.BusinessException;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * auth-service là facade của Keycloak (mục 12.2 COMMON-ARCHITECTURE, C08). Token endpoint gọi bằng client confidential
 * meetmate-auth-service; Admin REST API gọi bằng service account của cùng client (quyền manage-users, view-users).
 * Keycloak từ chối grant thì ném {@link GrantRejectedException}; lỗi mạng, 5xx, lỗi cấu hình thành
 * IDENTITY_PROVIDER_UNAVAILABLE. Không gọi khi đang giữ transaction. Không log mật khẩu, token, email (P13).
 */
@Component
public class KeycloakClient {
    private static final Logger log = LoggerFactory.getLogger(KeycloakClient.class);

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

    /** disabled là đang bị khóa tạm; lastFailure tính bằng mili giây epoch. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record BruteForceStatus(boolean disabled, long lastFailure) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record OAuthError(@JsonProperty("error") String error,
                              @JsonProperty("error_description") String description) {
    }
}
