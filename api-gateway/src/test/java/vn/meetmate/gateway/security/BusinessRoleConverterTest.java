package vn.meetmate.gateway.security;

import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class BusinessRoleConverterTest {
    private final BusinessRoleConverter converter = new BusinessRoleConverter("realm_access.roles");

    private static Jwt jwt(Map<String, Object> claims) {
        Jwt.Builder builder = Jwt.withTokenValue("t").header("alg", "RS256").subject("u1");
        claims.forEach(builder::claim);
        return builder.build();
    }

    private List<String> authorities(Jwt jwt) {
        return converter.convert(jwt).block().getAuthorities().stream().map(GrantedAuthority::getAuthority).toList();
    }

    @Test
    void singleBusinessRoleBecomesAuthority() {
        assertThat(authorities(jwt(Map.of("realm_access", Map.of("roles", List.of("USER", "offline_access"))))))
                .containsExactly("ROLE_USER");
        assertThat(authorities(jwt(Map.of("realm_access", Map.of("roles", List.of("ADMIN", "uma_authorization"))))))
                .containsExactly("ROLE_ADMIN");
    }

    @Test
    void bothOrNoBusinessRoleGivesNoAuthority() {
        assertThat(authorities(jwt(Map.of("realm_access", Map.of("roles", List.of("USER", "ADMIN")))))).isEmpty();
        assertThat(authorities(jwt(Map.of("realm_access", Map.of("roles", List.of("offline_access")))))).isEmpty();
        assertThat(authorities(jwt(Map.of("scope", "openid")))).isEmpty();
        assertThat(authorities(jwt(Map.of("realm_access", "USER")))).isEmpty();
    }

    @Test
    void roleFromOtherClaimIsIgnored() {
        assertThat(authorities(jwt(Map.of("roles", List.of("ADMIN"), "realm_access", Map.of("roles", List.of()))))).isEmpty();
    }

    @Test
    void principalIsSubject() {
        assertThat(converter.convert(jwt(Map.of("realm_access", Map.of("roles", List.of("USER"))))).block().getName())
                .isEqualTo("u1");
    }
}
