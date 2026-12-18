package vn.meetmate.auth.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import vn.meetmate.auth.common.ErrorCode;
import vn.meetmate.auth.exception.BusinessException;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withNoContent;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class KeycloakClientTest {
    private static final String OIDC = "http://kc.test/realms/meetmate/protocol/openid-connect";
    private static final String ADMIN = "http://kc.test/admin/realms/meetmate";
    private static final String TOKENS = """
            {"access_token":"access-1","expires_in":300,"refresh_token":"refresh-1","refresh_expires_in":604800,
             "token_type":"Bearer","session_state":"s-1","scope":"email profile"}
            """;

    private MockRestServiceServer oidc;
    private MockRestServiceServer admin;
    private KeycloakClient keycloak;

    @BeforeEach
    void setUp() {
        var oidcBuilder = RestClient.builder().baseUrl(OIDC);
        var adminBuilder = RestClient.builder().baseUrl(ADMIN);
        oidc = MockRestServiceServer.bindTo(oidcBuilder).build();
        admin = MockRestServiceServer.bindTo(adminBuilder).build();
        keycloak = new KeycloakClient(oidcBuilder.build(), adminBuilder.build(), new ObjectMapper(),
                "meetmate-auth-service", "secret");
    }

    @Test
    void passwordGrantSendsClientCredentialsAndReadsTokens() {
        oidc.expect(requestTo(OIDC + "/token")).andExpect(method(HttpMethod.POST))
                .andExpect(content().formDataContains(Map.of("grant_type", "password", "client_id", "meetmate-auth-service",
                        "client_secret", "secret", "username", "lan@meetmate.local", "password", "Matkhau123")))
                .andRespond(withSuccess(TOKENS, MediaType.APPLICATION_JSON));

        KeycloakClient.TokenSet tokens = keycloak.passwordGrant("lan@meetmate.local", "Matkhau123");

        assertThat(tokens.accessToken()).isEqualTo("access-1");
        assertThat(tokens.refreshToken()).isEqualTo("refresh-1");
        assertThat(tokens.expiresIn()).isEqualTo(300);
        assertThat(tokens.refreshExpiresIn()).isEqualTo(604800);
        assertThat(tokens.toString()).doesNotContain("access-1", "refresh-1");
        oidc.verify();
    }

    @Test
    void invalidGrantIsARejectionNotAnOutage() {
        oidc.expect(requestTo(OIDC + "/token")).andRespond(withStatus(HttpStatus.UNAUTHORIZED)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":\"invalid_grant\",\"error_description\":\"Invalid user credentials\"}"));
        oidc.expect(requestTo(OIDC + "/token")).andExpect(content().formDataContains(Map.of(
                        "grant_type", "refresh_token", "refresh_token", "refresh-old")))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"error\":\"invalid_grant\",\"error_description\":\"User disabled\"}"));

        assertThatThrownBy(() -> keycloak.passwordGrant("lan@meetmate.local", "sai"))
                .isInstanceOfSatisfying(GrantRejectedException.class, error -> assertThat(error.userDisabled()).isFalse());
        assertThatThrownBy(() -> keycloak.refreshGrant("refresh-old"))
                .isInstanceOfSatisfying(GrantRejectedException.class, error -> assertThat(error.userDisabled()).isTrue());
        oidc.verify();
    }

    @Test
    void outagesWrongClientAndBrokenBodiesAreUnavailable() {
        oidc.expect(requestTo(OIDC + "/token")).andRespond(withServerError());
        oidc.expect(requestTo(OIDC + "/token")).andRespond(withStatus(HttpStatus.UNAUTHORIZED)
                .contentType(MediaType.APPLICATION_JSON).body("{\"error\":\"invalid_client\"}"));
        oidc.expect(requestTo(OIDC + "/token")).andRespond(withSuccess("{\"access_token\":\"a\",\"expires_in\":300}",
                MediaType.APPLICATION_JSON));
        for (int i = 0; i < 3; i++) {
            assertThatThrownBy(() -> keycloak.passwordGrant("lan@meetmate.local", "Matkhau123"))
                    .isInstanceOfSatisfying(BusinessException.class, error ->
                            assertThat(error.getErrorCode()).isEqualTo(ErrorCode.IDENTITY_PROVIDER_UNAVAILABLE));
        }
        oidc.verify();
    }

    @Test
    void logoutTreatsRejectedTokensAsAlreadyLoggedOut() {
        oidc.expect(requestTo(OIDC + "/logout")).andExpect(method(HttpMethod.POST))
                .andExpect(content().formDataContains(Map.of("client_id", "meetmate-auth-service", "refresh_token", "r-1")))
                .andRespond(withNoContent());
        oidc.expect(requestTo(OIDC + "/logout")).andRespond(withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON).body("{\"error\":\"invalid_grant\",\"error_description\":\"Session not active\"}"));
        oidc.expect(requestTo(OIDC + "/logout")).andRespond(withServerError());
        oidc.expect(requestTo(OIDC + "/logout")).andRespond(withServerError());

        assertThatCode(() -> keycloak.logout("r-1")).doesNotThrowAnyException();
        assertThatCode(() -> keycloak.logout("r-2")).doesNotThrowAnyException();
        assertThatThrownBy(() -> keycloak.logout("r-3")).isInstanceOfSatisfying(BusinessException.class, error ->
                assertThat(error.getErrorCode()).isEqualTo(ErrorCode.IDENTITY_PROVIDER_UNAVAILABLE));
        assertThatCode(() -> keycloak.logoutQuietly("r-4")).doesNotThrowAnyException();
        oidc.verify();
    }

    @Test
    void readsBruteForceStatus() {
        UUID user = UUID.fromString("11111111-1111-4111-8111-111111111111");
        admin.expect(requestTo(ADMIN + "/attack-detection/brute-force/users/" + user)).andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("{\"numFailures\":5,\"disabled\":true,\"lastIPFailure\":\"10.0.0.1\","
                        + "\"lastFailure\":1765584000000}", MediaType.APPLICATION_JSON));
        admin.expect(requestTo(ADMIN + "/attack-detection/brute-force/users/" + user)).andRespond(withServerError());

        assertThat(keycloak.bruteForceStatus(user)).isEqualTo(new KeycloakClient.BruteForceStatus(true, 1765584000000L));
        assertThatThrownBy(() -> keycloak.bruteForceStatus(user)).isInstanceOf(BusinessException.class);
        admin.verify();
    }
}
