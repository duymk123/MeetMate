package vn.meetmate.task.config;

import vn.meetmate.task.common.Actor;
import vn.meetmate.task.common.BusinessRole;
import vn.meetmate.task.common.ServiceCaller;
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
            Map.of("meetmate-meeting-service", "SVC_MEETING"));

    @Test
    void userTokenBecomesActorWithOneBusinessRole() {
        var auth = converter.convert(jwt("meetmate-auth-service", List.of("default-roles-meetmate", "USER")));

        assertThat(auth.getPrincipal()).isEqualTo(new Actor(UUID.fromString(LAN), BusinessRole.USER, "lan@meetmate.local"));
        assertThat(auth.getAuthorities()).extracting(GrantedAuthority::getAuthority).containsExactly("ROLE_USER");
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
        var auth = converter.convert(jwt("meetmate-meeting-service", List.of("default-roles-meetmate")));

        assertThat(auth.getPrincipal()).isEqualTo(new ServiceCaller("meetmate-meeting-service"));
        assertThat(auth.getAuthorities()).extracting(GrantedAuthority::getAuthority)
                .containsExactly("ROLE_SVC_MEETING");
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
