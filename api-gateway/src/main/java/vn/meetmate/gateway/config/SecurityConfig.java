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
                        .pathMatchers(HttpMethod.POST, "/api/v1/auth/**").permitAll()

                        // WebSocket: handshake công khai, JWT kiểm ở frame đầu hoặc frame CONNECT tại service.
                        .pathMatchers(HttpMethod.GET, "/ws/audio", "/ws/realtime").permitAll()

                        .pathMatchers("/api/v1/admin/**").hasRole(ADMIN)
                        .pathMatchers("/api/v1/me", "/api/v1/me/**",
                                "/api/v1/teams/**", "/api/v1/team-invitations/**",
                                "/api/v1/meetings/**",
                                "/api/v1/transcripts/**", "/api/v1/recordings/**", "/api/v1/ai/**",
                                "/api/v1/tasks/**",
                                "/api/v1/focus/**",
                                "/api/v1/notifications/**")
                        .hasAnyRole(USER, ADMIN)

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
        // focus); ETag do ai (từng phần file ghi âm) và focus (danh mục) trả, Content-Disposition khi xuất biên bản.
        cors.setAllowedHeaders(List.of("Authorization", "Content-Type", "Idempotency-Key", "If-None-Match", "Accept"));
        cors.setExposedHeaders(List.of("X-Request-Id", "WWW-Authenticate", "Content-Disposition", "ETag"));
        cors.setAllowCredentials(false);
        cors.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", cors);
        return source;
    }
}
