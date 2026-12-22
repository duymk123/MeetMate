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

import java.net.URI;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withCreatedEntity;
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

    @Test
    void createUserSendsAVerifiedUserWithItsPasswordAndReadsTheId() {
        UUID user = UUID.fromString("22222222-2222-4222-8222-222222222222");
        admin.expect(requestTo(ADMIN + "/users")).andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.username").value("lan@meetmate.local"))
                .andExpect(jsonPath("$.email").value("lan@meetmate.local"))
                .andExpect(jsonPath("$.emailVerified").value(true))
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.firstName").value("Lan"))
                .andExpect(jsonPath("$.lastName").value("Nguyễn Thị"))
                .andExpect(jsonPath("$.credentials[0].type").value("password"))
                .andExpect(jsonPath("$.credentials[0].value").value("Matkhau123"))
                .andExpect(jsonPath("$.credentials[0].temporary").value(false))
                .andRespond(withCreatedEntity(URI.create(ADMIN + "/users/" + user)));

        assertThat(keycloak.createUser("lan@meetmate.local", "Nguyễn Thị Lan", "Matkhau123")).isEqualTo(user);
        admin.verify();
    }

    @Test
    void createUserMapsConflictAndPasswordPolicy() {
        admin.expect(requestTo(ADMIN + "/users")).andRespond(withStatus(HttpStatus.CONFLICT)
                .contentType(MediaType.APPLICATION_JSON).body("{\"errorMessage\":\"User exists with same email\"}"));
        admin.expect(requestTo(ADMIN + "/users")).andRespond(withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON).body("{\"errorMessage\":\"invalidPasswordNotEmailMessage\"}"));
        admin.expect(requestTo(ADMIN + "/users")).andRespond(withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON).body("{\"errorMessage\":\"error-invalid-length\"}"));

        assertThatThrownBy(() -> keycloak.createUser("lan@meetmate.local", "Lan", "Matkhau123"))
                .isInstanceOfSatisfying(BusinessException.class, error ->
                        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.EMAIL_ALREADY_REGISTERED));
        assertThatThrownBy(() -> keycloak.createUser("lan@meetmate.local", "Lan", "Matkhau123"))
                .isInstanceOfSatisfying(BusinessException.class, error ->
                        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.WEAK_PASSWORD));
        assertThatThrownBy(() -> keycloak.createUser("lan@meetmate.local", "Lan", "Matkhau123"))
                .isInstanceOfSatisfying(BusinessException.class, error ->
                        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.IDENTITY_PROVIDER_UNAVAILABLE));
        admin.verify();
    }

    @Test
    void assignRealmRoleLooksUpTheRoleThenMapsIt() {
        UUID user = UUID.fromString("22222222-2222-4222-8222-222222222222");
        admin.expect(requestTo(ADMIN + "/roles/USER")).andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("{\"id\":\"role-1\",\"name\":\"USER\",\"composite\":false}",
                        MediaType.APPLICATION_JSON));
        admin.expect(requestTo(ADMIN + "/users/" + user + "/role-mappings/realm")).andExpect(method(HttpMethod.POST))
                .andExpect(content().json("[{\"id\":\"role-1\",\"name\":\"USER\"}]"))
                .andRespond(withNoContent());

        keycloak.assignRealmRole(user, "USER");
        admin.verify();
    }

    @Test
    void setEnabledSendsOnlyTheEnabledFlag() {
        UUID user = UUID.fromString("22222222-2222-4222-8222-222222222222");
        admin.expect(requestTo(ADMIN + "/users/" + user)).andExpect(method(HttpMethod.PUT))
                .andExpect(content().json("{\"enabled\":false}", true)).andRespond(withNoContent());
        admin.expect(requestTo(ADMIN + "/users/" + user)).andExpect(method(HttpMethod.PUT))
                .andRespond(withServerError());
        admin.expect(requestTo(ADMIN + "/users/" + user)).andExpect(method(HttpMethod.PUT))
                .andRespond(withServerError());

        keycloak.setEnabled(user, false);
        assertThatThrownBy(() -> keycloak.setEnabled(user, true)).isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.IDENTITY_PROVIDER_UNAVAILABLE);
        assertThatCode(() -> keycloak.setEnabledQuietly(user, true)).doesNotThrowAnyException();
        admin.verify();
    }

    @Test
    void realmRolesKeepOnlyUserAndAdmin() {
        UUID user = UUID.fromString("22222222-2222-4222-8222-222222222222");
        admin.expect(requestTo(ADMIN + "/users/" + user + "/role-mappings/realm")).andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        [{"id":"r1","name":"default-roles-meetmate"},{"id":"r2","name":"ADMIN"},
                         {"id":"r3","name":"USER"}]""", MediaType.APPLICATION_JSON));

        assertThat(keycloak.realmRoles(user)).containsExactly("USER", "ADMIN");
        admin.verify();
    }

    @Test
    void deleteUserQuietlyNeverThrows() {
        UUID user = UUID.fromString("22222222-2222-4222-8222-222222222222");
        admin.expect(requestTo(ADMIN + "/users/" + user)).andExpect(method(HttpMethod.DELETE)).andRespond(withNoContent());
        admin.expect(requestTo(ADMIN + "/users/" + user)).andRespond(withServerError());

        assertThatCode(() -> keycloak.deleteUserQuietly(user)).doesNotThrowAnyException();
        assertThatCode(() -> keycloak.deleteUserQuietly(user)).doesNotThrowAnyException();
        admin.verify();
    }

    @Test
    void resetPasswordSetsAPermanentCredentialAndMapsThePolicy() {
        UUID user = UUID.fromString("22222222-2222-4222-8222-222222222222");
        admin.expect(requestTo(ADMIN + "/users/" + user + "/reset-password")).andExpect(method(HttpMethod.PUT))
                .andExpect(content().json("{\"type\":\"password\",\"value\":\"Matkhaumoi1\",\"temporary\":false}"))
                .andRespond(withNoContent());
        admin.expect(requestTo(ADMIN + "/users/" + user + "/reset-password")).andRespond(withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":\"invalidPasswordHistoryMessage\",\"error_description\":\"Invalid password\"}"));

        keycloak.resetPassword(user, "Matkhaumoi1");
        assertThatThrownBy(() -> keycloak.resetPassword(user, "Matkhaucu1"))
                .isInstanceOfSatisfying(BusinessException.class, error ->
                        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.WEAK_PASSWORD));
        admin.verify();
    }

    @Test
    void logsOutEverySessionAndClearsLoginFailures() {
        UUID user = UUID.fromString("22222222-2222-4222-8222-222222222222");
        admin.expect(requestTo(ADMIN + "/users/" + user + "/logout")).andExpect(method(HttpMethod.POST))
                .andRespond(withNoContent());
        admin.expect(requestTo(ADMIN + "/attack-detection/brute-force/users/" + user))
                .andExpect(method(HttpMethod.DELETE)).andRespond(withNoContent());
        admin.expect(requestTo(ADMIN + "/users/" + user + "/logout")).andRespond(withServerError());

        keycloak.logoutAllSessions(user);
        keycloak.clearLoginFailures(user);
        assertThatThrownBy(() -> keycloak.logoutAllSessions(user)).isInstanceOfSatisfying(BusinessException.class, error ->
                assertThat(error.getErrorCode()).isEqualTo(ErrorCode.IDENTITY_PROVIDER_UNAVAILABLE));
        admin.verify();
    }

    @Test
    void logoutOtherSessionsKeepsTheCurrentOne() {
        UUID user = UUID.fromString("22222222-2222-4222-8222-222222222222");
        admin.expect(requestTo(ADMIN + "/users/" + user + "/sessions")).andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("[{\"id\":\"s-current\",\"ipAddress\":\"10.0.0.1\"},{\"id\":\"s-other\"}]",
                        MediaType.APPLICATION_JSON));
        admin.expect(requestTo(ADMIN + "/sessions/s-other")).andExpect(method(HttpMethod.DELETE)).andRespond(withNoContent());

        keycloak.logoutOtherSessions(user, "s-current");
        admin.verify();
    }

    @Test
    void personNameFitsTheKeycloakUserProfile() {
        assertThat(KeycloakClient.personName("Nguyễn Thị Lan"))
                .isEqualTo(new KeycloakClient.PersonName("Lan", "Nguyễn Thị"));
        assertThat(KeycloakClient.personName("Minh")).isEqualTo(new KeycloakClient.PersonName("Minh", "Minh"));
        assertThat(KeycloakClient.personName("Lê  <Thu> Hà")).isEqualTo(new KeycloakClient.PersonName("Hà", "Lê Thu"));
        assertThat(KeycloakClient.personName("!!")).isEqualTo(new KeycloakClient.PersonName("MeetMate", "MeetMate"));
    }
}
