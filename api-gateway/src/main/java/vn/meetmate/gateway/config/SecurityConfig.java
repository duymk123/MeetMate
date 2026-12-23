package vn.meetmate.gateway.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.security.web.server.authorization.ServerAccessDeniedHandler;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsConfigurationSource;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;
import vn.meetmate.gateway.exception.GatewayErrorWriter;
import vn.meetmate.gateway.security.BusinessRoleConverter;

import java.util.Arrays;
import java.util.List;

/**
 * Security tại rìa (docs/api/README.md, mục "Quy ước chung"): Gateway chỉ kiểm đã đăng nhập và role ADMIN cho
 * /api/v1/admin/**; quyền theo nghiệp vụ (thành viên nhóm, chủ trì) do service tự kiểm. /internal/** luôn bị chặn,
 * path không khai báo bị từ chối. Desktop gửi Bearer trong header, không dùng cookie, nên tắt CSRF.
 */
@Configuration
@EnableWebFluxSecurity
public class SecurityConfig {
    private static final String ADMIN = "ADMIN";
    private static final String USER = "USER";

    private static final String[] ADMIN_GET = {
            "/api/v1/admin/users",
            "/api/v1/admin/users/stats",
            "/api/v1/admin/users/{userId}",
            "/api/v1/admin/teams/stats",
            "/api/v1/admin/meetings/stats",
            "/api/v1/admin/ai/settings",
            "/api/v1/admin/ai/stats",
            "/api/v1/admin/tasks/stats",
            "/api/v1/admin/focus/settings",
            "/api/v1/admin/focus/app-catalog/items",
    };
    private static final String[] ADMIN_POST = {
            "/api/v1/admin/users/{userId}/disable",
            "/api/v1/admin/users/{userId}/enable",
            "/api/v1/admin/ai/settings/test",
            "/api/v1/admin/focus/app-catalog/items",
    };
    private static final String[] ADMIN_PUT = {
            "/api/v1/admin/ai/settings",
            "/api/v1/admin/focus/settings",
            "/api/v1/admin/focus/app-catalog/items/{itemKey}",
    };
    private static final String[] ADMIN_DELETE = {
            "/api/v1/admin/focus/app-catalog/items/{itemKey}",
    };
    private static final String[] USER_GET = {
            "/api/v1/me",
            "/api/v1/teams",
            "/api/v1/teams/{teamId}",
            "/api/v1/teams/{teamId}/members",
            "/api/v1/teams/{teamId}/invitations",
            "/api/v1/team-invitations/me",
            "/api/v1/teams/{teamId}/focus-policy",
            "/api/v1/teams/{teamId}/settings",
            "/api/v1/meetings",
            "/api/v1/meetings/me",
            "/api/v1/meetings/{meetingId}",
            "/api/v1/meetings/{meetingId}/terms",
            "/api/v1/meetings/{meetingId}/participants",
            "/api/v1/meetings/{meetingId}/bookmarks",
            "/api/v1/meetings/{meetingId}/minutes",
            "/api/v1/meetings/{meetingId}/minutes/versions",
            "/api/v1/meetings/{meetingId}/minutes/versions/{versionNumber}",
            "/api/v1/meetings/{meetingId}/minutes/export",
            "/api/v1/transcripts/{meetingId}/segments",
            "/api/v1/transcripts/{meetingId}/segments/{segmentId}/audio",
            "/api/v1/transcripts/{meetingId}/search",
            "/api/v1/transcripts/search",
            "/api/v1/transcripts/{meetingId}/speakers",
            "/api/v1/transcripts/{meetingId}/processing",
            "/api/v1/recordings/uploads/{uploadId}",
            "/api/v1/ai/llm-modes",
            "/api/v1/tasks",
            "/api/v1/tasks/me",
            "/api/v1/tasks/suggestions",
            "/api/v1/tasks/{taskId}",
            "/api/v1/tasks/{taskId}/history",
            "/api/v1/focus/app-catalog",
            "/api/v1/focus/meetings/{meetingId}/live-status",
            "/api/v1/focus/meetings/{meetingId}/report",
            "/api/v1/focus/meetings/{meetingId}/report/participants/{userId}",
            "/api/v1/focus/me/meetings",
            "/api/v1/focus/me/meetings/{meetingId}",
            "/api/v1/notifications",
            "/api/v1/notifications/unread-count",
            "/api/v1/notifications/preferences",
    };
    private static final String[] USER_POST = {
            "/api/v1/me/password",
            "/api/v1/teams",
            "/api/v1/teams/join",
            "/api/v1/teams/{teamId}/ownership-transfer",
            "/api/v1/teams/{teamId}/leave",
            "/api/v1/teams/{teamId}/invitations",
            "/api/v1/teams/{teamId}/invitations/{invitationId}/revoke",
            "/api/v1/teams/{teamId}/invitations/{invitationId}/resend",
            "/api/v1/teams/{teamId}/invite-code",
            "/api/v1/team-invitations/{invitationId}/accept",
            "/api/v1/team-invitations/{invitationId}/decline",
            "/api/v1/meetings",
            "/api/v1/meetings/imports",
            "/api/v1/meetings/{meetingId}/cancel",
            "/api/v1/meetings/{meetingId}/consent",
            "/api/v1/meetings/{meetingId}/join",
            "/api/v1/meetings/{meetingId}/heartbeat",
            "/api/v1/meetings/{meetingId}/call-token",
            "/api/v1/meetings/{meetingId}/leave",
            "/api/v1/meetings/{meetingId}/start",
            "/api/v1/meetings/{meetingId}/pause",
            "/api/v1/meetings/{meetingId}/resume",
            "/api/v1/meetings/{meetingId}/end",
            "/api/v1/meetings/{meetingId}/bookmarks",
            "/api/v1/meetings/{meetingId}/minutes/publish",
            "/api/v1/meetings/{meetingId}/minutes/reopen",
            "/api/v1/meetings/{meetingId}/minutes/regenerate",
            "/api/v1/transcripts/{meetingId}/questions",
            "/api/v1/recordings/uploads",
            "/api/v1/recordings/uploads/{uploadId}/complete",
            "/api/v1/tasks",
            "/api/v1/tasks/suggestions/review",
            "/api/v1/tasks/{taskId}/start",
            "/api/v1/tasks/{taskId}/complete",
            "/api/v1/tasks/{taskId}/reopen",
            "/api/v1/tasks/{taskId}/cancel",
            "/api/v1/tasks/{taskId}/notes",
            "/api/v1/focus/sessions",
            "/api/v1/focus/sessions/{sessionId}/pause",
            "/api/v1/focus/sessions/{sessionId}/resume",
            "/api/v1/focus/sessions/{sessionId}/close",
            "/api/v1/focus/sessions/{sessionId}/warnings",
            "/api/v1/focus/warnings/{warningId}/acknowledge",
            "/api/v1/focus/warnings/{warningId}/disputes",
            "/api/v1/focus/warnings/{warningId}/dispute-resolution",
            "/api/v1/notifications/{notificationId}/read",
            "/api/v1/notifications/read-all",
    };
    private static final String[] USER_PUT = {
            "/api/v1/me/avatar",
            "/api/v1/teams/{teamId}/members/{userId}/role",
            "/api/v1/teams/{teamId}/focus-policy",
            "/api/v1/teams/{teamId}/settings",
            "/api/v1/meetings/{meetingId}/minutes",
            "/api/v1/transcripts/{meetingId}/speakers/{label}",
            "/api/v1/recordings/uploads/{uploadId}/parts/{partNumber}",
            "/api/v1/notifications/preferences",
    };
    private static final String[] USER_PATCH = {
            "/api/v1/me",
            "/api/v1/teams/{teamId}",
            "/api/v1/meetings/{meetingId}",
            "/api/v1/transcripts/{meetingId}/segments/{segmentId}",
            "/api/v1/tasks/{taskId}",
            "/api/v1/focus/sessions/{sessionId}",
            "/api/v1/focus/warnings/{warningId}",
    };
    private static final String[] USER_DELETE = {
            "/api/v1/teams/{teamId}/members/{userId}",
            "/api/v1/teams/{teamId}/invite-code",
            "/api/v1/meetings/{meetingId}/bookmarks/{bookmarkId}",
    };

    @Bean
    SecurityWebFilterChain securityWebFilterChain(ServerHttpSecurity http, ReactiveJwtDecoder decoder,
                                                  @Value("${meetmate.security.role-claim}") String roleClaim) {
        ServerAuthenticationEntryPoint unauthorized = (exchange, error) -> {
            exchange.getResponse().getHeaders().set("WWW-Authenticate", "Bearer");
            return GatewayErrorWriter.write(exchange, HttpStatus.UNAUTHORIZED, "UNAUTHORIZED",
                    "Authentication required");
        };
        ServerAccessDeniedHandler forbidden = (exchange, error) ->
                GatewayErrorWriter.write(exchange, HttpStatus.FORBIDDEN, "FORBIDDEN", "Access denied");

        return http
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .logout(ServerHttpSecurity.LogoutSpec::disable)
                .requestCache(ServerHttpSecurity.RequestCacheSpec::disable)
                .cors(Customizer.withDefaults())
                .authorizeExchange(auth -> auth
                        // Không bao giờ đi qua Gateway.
                        .pathMatchers("/internal/**").denyAll()
                        .pathMatchers(HttpMethod.GET, "/actuator/health").permitAll()
                        .pathMatchers("/actuator/**").denyAll()
                        .pathMatchers(HttpMethod.OPTIONS, "/api/**").permitAll()

                        // Đăng ký, đăng nhập, refresh, đăng xuất, quên mật khẩu: chưa có access token.
                        .pathMatchers(HttpMethod.POST,
                                "/api/v1/auth/register/otp", "/api/v1/auth/register/verify", "/api/v1/auth/register",
                                "/api/v1/auth/desktop/login", "/api/v1/auth/desktop/refresh",
                                "/api/v1/auth/desktop/logout",
                                "/api/v1/auth/password/forgot", "/api/v1/auth/password/verify",
                                "/api/v1/auth/password/reset").permitAll()

                        // WebSocket: handshake công khai, JWT kiểm ở frame đầu hoặc frame CONNECT tại service.
                        .pathMatchers(HttpMethod.GET, "/ws/audio", "/ws/realtime").permitAll()

                        // Từ đây chép đúng method và path của docs/api/*-openapi.yaml; GatewayRouteSecurityTest đối chiếu.
                        .pathMatchers(HttpMethod.GET, ADMIN_GET).hasRole(ADMIN)
                        .pathMatchers(HttpMethod.POST, ADMIN_POST).hasRole(ADMIN)
                        .pathMatchers(HttpMethod.PUT, ADMIN_PUT).hasRole(ADMIN)
                        .pathMatchers(HttpMethod.DELETE, ADMIN_DELETE).hasRole(ADMIN)

                        .pathMatchers(HttpMethod.GET, USER_GET).hasAnyRole(USER, ADMIN)
                        .pathMatchers(HttpMethod.POST, USER_POST).hasAnyRole(USER, ADMIN)
                        .pathMatchers(HttpMethod.PUT, USER_PUT).hasAnyRole(USER, ADMIN)
                        .pathMatchers(HttpMethod.PATCH, USER_PATCH).hasAnyRole(USER, ADMIN)
                        .pathMatchers(HttpMethod.DELETE, USER_DELETE).hasAnyRole(USER, ADMIN)

                        .anyExchange().denyAll())
                .oauth2ResourceServer(resource -> resource
                        .jwt(jwt -> jwt.jwtDecoder(decoder).jwtAuthenticationConverter(new BusinessRoleConverter(roleClaim)))
                        .authenticationEntryPoint(unauthorized)
                        .accessDeniedHandler(forbidden))
                .exceptionHandling(errors -> errors.authenticationEntryPoint(unauthorized).accessDeniedHandler(forbidden))
                .build();
    }

    /** Cùng cách xác minh với các service: RS256, issuer, audience, exp và nbf mặc định. */
    @Bean
    ReactiveJwtDecoder jwtDecoder(@Value("${meetmate.security.issuer}") String issuer,
                                  @Value("${meetmate.security.jwk-set-uri}") String jwkSetUri,
                                  @Value("${meetmate.security.audience:}") String audience) {
        NimbusReactiveJwtDecoder decoder = NimbusReactiveJwtDecoder.withJwkSetUri(jwkSetUri)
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

    /**
     * Gateway là nơi duy nhất trả header CORS (mục 12.5 COMMON-ARCHITECTURE). Desktop giữ refresh token ở main
     * process, không gửi cookie, nên tắt allowCredentials; origin vẫn liệt kê cụ thể.
     */
    @Bean
    CorsConfigurationSource corsConfigurationSource(
            @Value("${meetmate.gateway.cors-allowed-origins}") String origins) {
        List<String> allowed = Arrays.stream(origins.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
        if (allowed.contains("*")) {
            throw new IllegalArgumentException("CORS origins must be listed explicitly");
        }
        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOrigins(allowed);
        cors.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        // Theo header khai trong OpenAPI: Idempotency-Key (team, meeting, task), If-None-Match (danh mục ứng dụng của
        // focus). X-Client-Version để log phiên bản desktop, Date để desktop tính lệch đồng hồ (desktop.md).
        // ETag do ai (từng phần file ghi âm) và focus (danh mục) trả, Content-Disposition khi xuất biên bản.
        cors.setAllowedHeaders(List.of("Authorization", "Content-Type", "Idempotency-Key", "If-None-Match", "Accept",
                "X-Client-Version"));
        cors.setExposedHeaders(List.of("X-Request-Id", "WWW-Authenticate", "Content-Disposition", "ETag",
                "Date"));
        cors.setAllowCredentials(false);
        cors.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", cors);
        return source;
    }
}
