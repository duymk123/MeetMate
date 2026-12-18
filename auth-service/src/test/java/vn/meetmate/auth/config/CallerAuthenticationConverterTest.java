package vn.meetmate.auth.config;

import vn.meetmate.auth.common.Actor;
import vn.meetmate.auth.common.BusinessRole;
import vn.meetmate.auth.common.ServiceCaller;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CallerAuthenticationConverterTest {
    private static final String LAN = "11111111-1111-4111-8111-111111111111";

    private final CallerAuthenticationConverter converter = new CallerAuthenticationConverter("realm_access.roles",
            Map.of("meetmate-team-service", "SVC_TEAM"));

    @Test
    void userTokenBecomesActorWithOneBusinessRole() {
        var auth = converter.convert(jwt("meetmate-auth-service", List.of("default-roles-meetmate", "USER")));

        assertThat(auth.getPrincipal()).isEqualTo(new Actor(UUID.fromString(LAN), BusinessRole.USER, "lan@meetmate.local"));
        assertThat(auth.getAuthorities()).extracting(GrantedAuthority::getAuthority).containsExactly("ROLE_USER");
    }

    @Test
    void userTokenCarriesItsKeycloakSession() {
        Instant now = Instant.now();
        Jwt token = Jwt.withTokenValue("token").header("alg", "RS256").subject(LAN).issuedAt(now)
                .expiresAt(now.plusSeconds(300)).claim("azp", "meetmate-auth-service").claim("sid", "session-1")
                .claim("realm_access", Map.of("roles", List.of("USER"))).build();

        assertThat(((Actor) converter.convert(token).getPrincipal()).sessionId()).isEqualTo("session-1");
    }

    @Test
    void tokenWithTwoBusinessRolesIsRejected() {
        assertThatThrownBy(() -> converter.convert(jwt("meetmate-auth-service", List.of("USER", "ADMIN"))))
                .isInstanceOf(OAuth2AuthenticationException.class);
    }

    @Test
    void tokenWithoutBusinessRoleIsRejected() {
        assertThatThrownBy(() -> converter.convert(jwt("meetmate-auth-service", List.of("offline_access"))))
                .isInstanceOf(OAuth2AuthenticationException.class);
    }

    @Test
    void allowedServiceTokenBecomesServiceCaller() {
        var auth = converter.convert(jwt("meetmate-team-service", List.of("default-roles-meetmate")));

        assertThat(auth.getPrincipal()).isEqualTo(new ServiceCaller("meetmate-team-service"));
        assertThat(auth.getAuthorities()).extracting(GrantedAuthority::getAuthority)
                .containsExactly("ROLE_SVC_TEAM");
    }

    @Test
    void unknownServiceTokenIsRejected() {
        assertThatThrownBy(() -> converter.convert(jwt("meetmate-unknown-service", List.of("default-roles-meetmate"))))
                .isInstanceOf(OAuth2AuthenticationException.class);
    }

    private static Jwt jwt(String azp, List<String> roles) {
        Instant now = Instant.now();
        return Jwt.withTokenValue("token").header("alg", "RS256")
                .subject(LAN).issuedAt(now).expiresAt(now.plusSeconds(300))
                .claim("azp", azp).claim("email", "lan@meetmate.local").claim("email_verified", true)
                .claim("realm_access", Map.of("roles", roles))
                .build();
    }
}
