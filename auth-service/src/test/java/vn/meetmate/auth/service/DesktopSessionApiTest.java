package vn.meetmate.auth.service;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import vn.meetmate.auth.client.GrantRejectedException;
import vn.meetmate.auth.client.KeycloakClient;
import vn.meetmate.auth.client.KeycloakClient.BruteForceStatus;
import vn.meetmate.auth.client.KeycloakClient.TokenSet;
import vn.meetmate.auth.common.Actor;
import vn.meetmate.auth.common.BusinessRole;
import vn.meetmate.auth.common.ErrorCode;
import vn.meetmate.auth.exception.BusinessException;
import vn.meetmate.auth.messaging.OutboxPublisher;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.lessThanOrEqualTo;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** UC-AUTH-02 Đăng nhập: /auth/desktop/login, /auth/desktop/refresh, GET /me. Keycloak được mock. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:authsession;MODE=MySQL;DB_CLOSE_DELAY=-1", "spring.datasource.username=sa",
        "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=none", "spring.flyway.enabled=false"})
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DesktopSessionApiTest {
    private static final TokenSet TOKENS = new TokenSet("access-1", 300, "refresh-1", 604800);

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @MockitoBean KeycloakClient keycloak;
    @MockitoBean OutboxPublisher publisher;
    private UUID lan;
    private String email;

    @BeforeAll
    void schema() throws Exception {
        AuthTestSchema.create(db);
    }

    @BeforeEach
    void profile() {
        reset(keycloak);
        email = "lan-" + UUID.randomUUID() + "@meetmate.local";
        lan = AuthTestSchema.insertProfile(db, email, "Nguyễn Thị Lan", "Lan");
    }

    @Test
    void loginLowercasesEmailReturnsTokensAndRecordsLastLogin() throws Exception {
        when(keycloak.passwordGrant(email, "Matkhau123")).thenReturn(TOKENS);

        login(email.toUpperCase(), "Matkhau123").andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.accessToken").value("access-1"))
                .andExpect(jsonPath("$.expiresIn").value(300))
                .andExpect(jsonPath("$.refreshToken").value("refresh-1"))
                .andExpect(jsonPath("$.refreshExpiresIn").value(604800))
                .andExpect(jsonPath("$.tokenType").value("Bearer"));

        assertThat(db.queryForObject("SELECT last_login_at FROM user_profiles WHERE id = ?", Object.class,
                lan.toString())).isNotNull();
    }

    @Test
    void wrongPasswordAndUnknownEmailGiveTheSameError() throws Exception {
        when(keycloak.passwordGrant(anyString(), anyString())).thenThrow(new GrantRejectedException("Invalid user credentials"));
        when(keycloak.bruteForceStatus(lan)).thenReturn(new BruteForceStatus(false, 0));

        login(email, "sai-mat-khau1").andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        login("khong-co@meetmate.local", "sai-mat-khau1").andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        assertThat(db.queryForObject("SELECT last_login_at FROM user_profiles WHERE id = ?", Object.class,
                lan.toString())).isNull();
    }

    @Test
    void disabledAccountIsReported() throws Exception {
        AuthTestSchema.disable(db, lan);
        when(keycloak.passwordGrant(anyString(), anyString())).thenThrow(new GrantRejectedException("Account disabled"));

        login(email, "Matkhau123").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCOUNT_DISABLED"));
        verify(keycloak, never()).bruteForceStatus(any());
    }

    @Test
    void temporarilyLockedAccountReportsTheRemainingWait() throws Exception {
        when(keycloak.passwordGrant(anyString(), anyString())).thenThrow(new GrantRejectedException("Invalid user credentials"));
        when(keycloak.bruteForceStatus(lan))
                .thenReturn(new BruteForceStatus(true, System.currentTimeMillis() - 60_000));

        login(email, "Matkhau123").andExpect(status().is(423))
                .andExpect(jsonPath("$.code").value("ACCOUNT_TEMPORARILY_LOCKED"))
                .andExpect(jsonPath("$.retryAfterSeconds", allOf(greaterThan(800), lessThanOrEqualTo(840))));
    }

    @Test
    void lockStatusUnavailableStillReportsInvalidCredentials() throws Exception {
        when(keycloak.passwordGrant(anyString(), anyString())).thenThrow(new GrantRejectedException("Invalid user credentials"));
        when(keycloak.bruteForceStatus(lan)).thenThrow(unavailable());

        login(email, "Matkhau123").andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
    }

    @Test
    void keycloakOutageIsServiceUnavailable() throws Exception {
        when(keycloak.passwordGrant(anyString(), anyString())).thenThrow(unavailable());

        login(email, "Matkhau123").andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("IDENTITY_PROVIDER_UNAVAILABLE"));
    }

    @Test
    void invalidLoginBodyIsRejectedBeforeKeycloak() throws Exception {
        mvc.perform(post("/api/v1/auth/desktop/login").contentType(APPLICATION_JSON)
                        .content("{\"email\":\"khong-phai-email\",\"password\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors.length()").value(2));
        verify(keycloak, never()).passwordGrant(anyString(), anyString());
    }

    @Test
    void refreshRotatesTokens() throws Exception {
        when(keycloak.refreshGrant("refresh-0")).thenReturn(TOKENS);

        refresh("refresh-0").andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.refreshToken").value("refresh-1"));
    }

    @Test
    void rejectedRefreshTokenEndsItsSession() throws Exception {
        when(keycloak.refreshGrant("refresh-reused"))
                .thenThrow(new GrantRejectedException("Maximum allowed refresh token reuse exceeded"));
        when(keycloak.refreshGrant("refresh-disabled")).thenThrow(new GrantRejectedException("User disabled"));

        refresh("refresh-reused").andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"));
        refresh("refresh-disabled").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCOUNT_DISABLED"));
        // BR-AUTH-06: token cũ bị dùng lại thì phiên đó bị thu hồi.
        verify(keycloak).logoutQuietly("refresh-reused");
        verify(keycloak).logoutQuietly("refresh-disabled");
    }

    @Test
    void meReturnsTheProfileOfTheTokenOwner() throws Exception {
        var actor = new Actor(lan, BusinessRole.USER, email);
        var auth = new UsernamePasswordAuthenticationToken(actor, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));

        mvc.perform(get("/api/v1/me").with(authentication(auth))).andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(lan.toString()))
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.fullName").value("Nguyễn Thị Lan"))
                .andExpect(jsonPath("$.displayName").value("Lan"))
                .andExpect(jsonPath("$.avatarUrl").value(nullValue()))
                .andExpect(jsonPath("$.roles[0]").value("USER"))
                .andExpect(jsonPath("$.roles.length()").value(1))
                .andExpect(jsonPath("$.createdAt").value("2026-12-13T02:00:00Z"))
                .andExpect(jsonPath("$.version").value(0));
    }

    @Test
    void meRequiresAToken() throws Exception {
        mvc.perform(get("/api/v1/me")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    private ResultActions login(String email, String password) throws Exception {
        return mvc.perform(post("/api/v1/auth/desktop/login").contentType(APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"));
    }

    private ResultActions refresh(String token) throws Exception {
        return mvc.perform(post("/api/v1/auth/desktop/refresh").contentType(APPLICATION_JSON)
                .content("{\"refreshToken\":\"" + token + "\"}"));
    }

    private static BusinessException unavailable() {
        return new BusinessException(ErrorCode.IDENTITY_PROVIDER_UNAVAILABLE, "Identity provider unavailable");
    }
}
