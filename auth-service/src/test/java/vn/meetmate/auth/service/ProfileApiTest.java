package vn.meetmate.auth.service;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockito.InOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import vn.meetmate.auth.client.AvatarStorage;
import vn.meetmate.auth.client.GrantRejectedException;
import vn.meetmate.auth.client.KeycloakClient;
import vn.meetmate.auth.client.KeycloakClient.TokenSet;
import vn.meetmate.auth.common.Actor;
import vn.meetmate.auth.common.BusinessRole;
import vn.meetmate.auth.common.ErrorCode;
import vn.meetmate.auth.exception.BusinessException;
import vn.meetmate.auth.messaging.OutboxPublisher;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** UC-AUTH-05 Xem và cập nhật hồ sơ: PATCH /me, PUT /me/avatar, POST /me/password. Keycloak và MinIO được mock. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:authprofile;MODE=MySQL;DB_CLOSE_DELAY=-1", "spring.datasource.username=sa",
        "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=none", "spring.flyway.enabled=false"})
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ProfileApiTest {
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 0, 0, 0, 13};
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 16};

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @MockitoBean KeycloakClient keycloak;
    @MockitoBean AvatarStorage avatars;
    @MockitoBean OutboxPublisher publisher;
    private UUID lan;
    private String email;

    @BeforeAll
    void schema() throws Exception {
        AuthTestSchema.create(db);
    }

    @BeforeEach
    void profile() {
        reset(keycloak, avatars);
        email = "lan-" + UUID.randomUUID() + "@meetmate.local";
        lan = AuthTestSchema.insertProfile(db, email, "Nguyễn Thị Lan", "Lan");
    }

    @Test
    void patchChangesOnlyTheSentFieldsAndBumpsTheVersion() throws Exception {
        update("{\"fullName\":\"  Nguyễn Thị Lan Anh \",\"version\":0}").andExpect(status().isOk())
                .andExpect(jsonPath("$.fullName").value("Nguyễn Thị Lan Anh"))
                .andExpect(jsonPath("$.displayName").value("Lan"))
                .andExpect(jsonPath("$.version").value(1));
        update("{\"displayName\":\"Lan Anh\",\"version\":1}").andExpect(status().isOk())
                .andExpect(jsonPath("$.fullName").value("Nguyễn Thị Lan Anh"))
                .andExpect(jsonPath("$.displayName").value("Lan Anh"))
                .andExpect(jsonPath("$.version").value(2));
    }

    @Test
    void staleVersionIsAConcurrentUpdate() throws Exception {
        update("{\"displayName\":\"Lan Anh\",\"version\":3}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_UPDATE"));
        assertThat(db.queryForObject("SELECT display_name FROM user_profiles WHERE id = ?", String.class, lan.toString()))
                .isEqualTo("Lan");
    }

    @Test
    void namesOutsideTheLimitsAreValidationErrors() throws Exception {
        update("{\"displayName\":\" A \",\"version\":0}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("displayName"));
        update("{\"fullName\":\"Nguyễn Thị Lan\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("version"));
    }

    @Test
    void avatarIsStoredSignedAndReplacesThePreviousOne() throws Exception {
        when(avatars.url(anyString())).thenAnswer(call -> "http://localhost:9000/meetmate-avatars/" + call.getArgument(0));

        avatar(PNG, "image/png").andExpect(status().isOk())
                .andExpect(jsonPath("$.avatarUrl").value(org.hamcrest.Matchers.startsWith(
                        "http://localhost:9000/meetmate-avatars/users/" + lan + "/")))
                .andExpect(jsonPath("$.version").value(1));
        String first = db.queryForObject("SELECT avatar_object_key FROM user_profiles WHERE id = ?", String.class,
                lan.toString());
        assertThat(first).startsWith("users/" + lan + "/").endsWith(".png");
        verify(avatars).put(first, PNG, "image/png");

        // Content-Type do client gửi không quyết định định dạng.
        avatar(JPEG, "application/octet-stream").andExpect(status().isOk());
        verify(avatars).put(startsWith("users/" + lan + "/"), eq(JPEG), eq("image/jpeg"));
        verify(avatars).deleteQuietly(first);
    }

    @Test
    void nonImagesAndFilesOverTwoMegabytesAreRejected() throws Exception {
        byte[] tooLarge = Arrays.copyOf(PNG, 2 * 1024 * 1024 + 1);

        avatar("<svg></svg>".getBytes(), "image/png").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_AVATAR"));
        avatar(tooLarge, "image/png").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_AVATAR"));
        verify(avatars, never()).put(anyString(), any(), anyString());
    }

    @Test
    void storageOutageLeavesTheProfileUnchanged() throws Exception {
        doThrow(new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "down"))
                .when(avatars).put(anyString(), any(), anyString());

        avatar(PNG, "image/png").andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
        assertThat(db.queryForObject("SELECT version FROM user_profiles WHERE id = ?", Long.class, lan.toString())).isZero();
    }

    @Test
    void changePasswordChecksTheCurrentOneAndKeepsOnlyThisSession() throws Exception {
        when(keycloak.passwordGrant(email, "Matkhau123")).thenReturn(new TokenSet("access-x", 300, "refresh-x", 1800));

        changePassword("Matkhau123", "Matkhaumoi1").andExpect(status().isNoContent());

        InOrder order = inOrder(keycloak);
        order.verify(keycloak).logoutQuietly("refresh-x");
        order.verify(keycloak).logoutOtherSessions(lan, "session-1");
        order.verify(keycloak).resetPassword(lan, "Matkhaumoi1");
    }

    @Test
    void wrongCurrentPasswordOrWeakNewPasswordChangesNothing() throws Exception {
        when(keycloak.passwordGrant(anyString(), anyString())).thenThrow(new GrantRejectedException("Invalid user credentials"));

        changePassword("sai-mat-khau1", "Matkhaumoi1").andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        changePassword("Matkhau123", "matkhaumoi").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("WEAK_PASSWORD"));
        verify(keycloak, never()).resetPassword(any(), anyString());
        verify(keycloak, never()).logoutOtherSessions(any(), any());
    }

    @Test
    void profileChangesNeedAToken() throws Exception {
        mvc.perform(patch("/api/v1/me").contentType(APPLICATION_JSON).content("{\"version\":0}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/me/password").contentType(APPLICATION_JSON)
                .content("{\"currentPassword\":\"a\",\"newPassword\":\"b\"}")).andExpect(status().isUnauthorized());
    }

    private RequestPostProcessor lan() {
        var actor = new Actor(lan, BusinessRole.USER, email, "session-1");
        return authentication(new UsernamePasswordAuthenticationToken(actor, null,
                List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }

    private ResultActions update(String body) throws Exception {
        return mvc.perform(patch("/api/v1/me").with(lan()).contentType(APPLICATION_JSON).content(body));
    }

    private ResultActions avatar(byte[] content, String contentType) throws Exception {
        return mvc.perform(multipart(org.springframework.http.HttpMethod.PUT, "/api/v1/me/avatar")
                .file(new MockMultipartFile("file", "anh", contentType, content)).with(lan()));
    }

    private ResultActions changePassword(String current, String next) throws Exception {
        return mvc.perform(post("/api/v1/me/password").with(lan()).contentType(APPLICATION_JSON)
                .content("{\"currentPassword\":\"" + current + "\",\"newPassword\":\"" + next + "\"}"));
    }
}
