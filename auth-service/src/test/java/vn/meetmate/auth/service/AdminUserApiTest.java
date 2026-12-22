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
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import vn.meetmate.auth.client.AvatarStorage;
import vn.meetmate.auth.client.KeycloakClient;
import vn.meetmate.auth.common.Actor;
import vn.meetmate.auth.common.BusinessRole;
import vn.meetmate.auth.common.ErrorCode;
import vn.meetmate.auth.exception.BusinessException;
import vn.meetmate.auth.messaging.OutboxPublisher;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** MINH-29 (UC-ADM-01), MINH-30 (UC-ADM-05): /api/v1/admin/users. Keycloak được mock, H2 chế độ MySQL. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:authadmin;MODE=MySQL;DB_CLOSE_DELAY=-1", "spring.datasource.username=sa",
        "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=none", "spring.flyway.enabled=false"})
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AdminUserApiTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @MockitoBean KeycloakClient keycloak;
    @MockitoBean AvatarStorage avatars;
    @MockitoBean OutboxPublisher publisher;
    private UUID admin;
    private UUID lan;
    private UUID minh;

    @BeforeAll
    void schema() throws Exception {
        AuthTestSchema.create(db);
    }

    @BeforeEach
    void users() {
        reset(keycloak);
        db.update("DELETE FROM admin_audit_logs");
        db.update("DELETE FROM user_profiles");
        admin = AuthTestSchema.insertProfile(db, "admin@meetmate.local", "Quản trị viên", "Admin");
        lan = AuthTestSchema.insertProfile(db, "lan@meetmate.local", "Nguyễn Thị Lan", "Lan");
        minh = AuthTestSchema.insertProfile(db, "minh@example.com", "Trần Văn Minh", "Minh");
        db.update("UPDATE user_profiles SET created_at = TIMESTAMP '2026-12-14 02:00:00' WHERE id = ?", minh.toString());
        when(keycloak.realmRoles(any())).thenReturn(List.of("USER"));
        when(keycloak.realmRoles(admin)).thenReturn(List.of("ADMIN"));
    }

    @Test
    void listSearchesFiltersSortsAndPagesWithRolesFromKeycloak() throws Exception {
        mvc.perform(get("/api/v1/admin/users").with(admin())).andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(3)))
                .andExpect(jsonPath("$.content[0].userId").value(minh.toString()))
                .andExpect(jsonPath("$.page.totalElements").value(3));
        mvc.perform(get("/api/v1/admin/users").param("q", "LAN").with(admin())).andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].email").value("lan@meetmate.local"))
                .andExpect(jsonPath("$.content[0].roles[0]").value("USER"))
                .andExpect(jsonPath("$.content[0].status").value("ACTIVE"));
        // Tìm theo email; ký tự % trong q không phải ký tự đại diện.
        mvc.perform(get("/api/v1/admin/users").param("q", "example.com").with(admin()))
                .andExpect(jsonPath("$.content[0].userId").value(minh.toString()));
        mvc.perform(get("/api/v1/admin/users").param("q", "%").with(admin()))
                .andExpect(jsonPath("$.content", hasSize(0)));
        mvc.perform(get("/api/v1/admin/users").param("sort", "email,asc").param("size", "2").with(admin()))
                .andExpect(jsonPath("$.content[0].roles[0]").value("ADMIN"))
                .andExpect(jsonPath("$.content[1].email").value("lan@meetmate.local"))
                .andExpect(jsonPath("$.page.totalPages").value(2));
        AuthTestSchema.disable(db, lan);
        mvc.perform(get("/api/v1/admin/users").param("status", "DISABLED").with(admin()))
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].disabledReason").value("Vi phạm quy định"));

        for (String[] bad : new String[][]{{"sort", "password,asc"}, {"sort", "email,up"}, {"status", "LOCKED"},
                {"size", "101"}, {"page", "-1"}, {"q", "x".repeat(101)}}) {
            mvc.perform(get("/api/v1/admin/users").param(bad[0], bad[1]).with(admin()))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
    }

    @Test
    void detailHasLastLoginAndKeycloakOutageIs503() throws Exception {
        db.update("UPDATE user_profiles SET last_login_at = TIMESTAMP '2026-12-20 01:00:00' WHERE id = ?",
                lan.toString());
        mvc.perform(get("/api/v1/admin/users/" + lan).with(admin())).andExpect(status().isOk())
                .andExpect(jsonPath("$.fullName").value("Nguyễn Thị Lan"))
                .andExpect(jsonPath("$.lastLoginAt").value("2026-12-20T01:00:00Z"))
                .andExpect(jsonPath("$.disabledBy").value(nullValue()));
        mvc.perform(get("/api/v1/admin/users/" + UUID.randomUUID()).with(admin()))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        when(keycloak.realmRoles(lan)).thenThrow(unavailable());
        mvc.perform(get("/api/v1/admin/users/" + lan).with(admin()))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("IDENTITY_PROVIDER_UNAVAILABLE"));
    }

    @Test
    void disableTurnsOffKeycloakRevokesSessionsThenRecordsReason() throws Exception {
        disable(lan, "{\"reason\":\"  Gửi nội dung rác  \"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DISABLED"))
                .andExpect(jsonPath("$.disabledReason").value("Gửi nội dung rác"))
                .andExpect(jsonPath("$.disabledAt").exists());
        InOrder order = inOrder(keycloak);
        order.verify(keycloak).setEnabled(lan, false);
        order.verify(keycloak).logoutAllSessions(lan);
        var row = db.queryForMap("SELECT status, disabled_by, disabled_reason FROM user_profiles WHERE id = ?",
                lan.toString());
        assertThat(row).containsEntry("STATUS", "DISABLED").containsEntry("DISABLED_BY", admin.toString());
        var log = db.queryForMap("SELECT admin_id, action, target_user_id, details FROM admin_audit_logs");
        assertThat(log).containsEntry("ADMIN_ID", admin.toString()).containsEntry("ACTION", "USER_DISABLED")
                .containsEntry("TARGET_USER_ID", lan.toString());
        assertThat(new String((byte[]) log.get("DETAILS"), java.nio.charset.StandardCharsets.UTF_8)).contains("Gửi nội dung rác");

        // Khóa lại người đã bị khóa: vẫn tắt ở Keycloak, không thêm nhật ký, giữ lý do cũ.
        disable(lan, "{\"reason\":\"Lần hai\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.disabledReason").value("Gửi nội dung rác"));
        assertThat(db.queryForObject("SELECT COUNT(*) FROM admin_audit_logs", Integer.class)).isEqualTo(1);

        // Mở khóa (A1): bật ở Keycloak, xóa thông tin khóa, ghi nhật ký.
        mvc.perform(post("/api/v1/admin/users/" + lan + "/enable").with(admin())).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.disabledReason").value(nullValue()));
        verify(keycloak).setEnabled(lan, true);
        assertThat(db.queryForList("SELECT action FROM admin_audit_logs ORDER BY created_at, action", String.class))
                .containsExactlyInAnyOrder("USER_DISABLED", "USER_ENABLED");
    }

    @Test
    void disableRejectsSelfMissingUserBadReasonAndKeepsDbWhenKeycloakFails() throws Exception {
        disable(admin, "{\"reason\":\"Thử\"}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CANNOT_DISABLE_SELF"));
        disable(UUID.randomUUID(), "{\"reason\":\"Thử\"}").andExpect(status().isNotFound());
        for (String body : List.of("{}", "{\"reason\":\"   \"}", "{\"reason\":\"" + "x".repeat(501) + "\"}")) {
            disable(lan, body).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
        verify(keycloak, never()).setEnabled(any(), anyBoolean());

        doThrow(unavailable()).when(keycloak).logoutAllSessions(lan);
        disable(lan, "{\"reason\":\"Thử\"}").andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("IDENTITY_PROVIDER_UNAVAILABLE"));
        assertThat(db.queryForObject("SELECT status FROM user_profiles WHERE id = ?", String.class, lan.toString()))
                .isEqualTo("ACTIVE");
        assertThat(db.queryForObject("SELECT COUNT(*) FROM admin_audit_logs", Integer.class)).isZero();
    }

    @Test
    void databaseFailureAfterKeycloakRestoresTheAccount() throws Exception {
        db.execute("ALTER TABLE admin_audit_logs RENAME TO admin_audit_logs_off");
        try {
            disable(lan, "{\"reason\":\"Thử\"}").andExpect(status().is5xxServerError());
        } finally {
            db.execute("ALTER TABLE admin_audit_logs_off RENAME TO admin_audit_logs");
        }
        verify(keycloak).setEnabled(lan, false);
        verify(keycloak).setEnabledQuietly(lan, true);
        assertThat(db.queryForObject("SELECT status FROM user_profiles WHERE id = ?", String.class, lan.toString()))
                .isEqualTo("ACTIVE");
    }

    @Test
    void statsCountOnlyNumbers() throws Exception {
        AuthTestSchema.disable(db, minh);
        // Kỳ tính lùi từ lúc chạy test: chỉ Lan vừa tạo, hai người còn lại tạo từ lâu.
        db.update("UPDATE user_profiles SET created_at = TIMESTAMP '2020-01-01 00:00:00'");
        db.update("UPDATE user_profiles SET created_at = ? WHERE id = ?",
                java.time.LocalDateTime.now(java.time.ZoneOffset.UTC), lan.toString());
        mvc.perform(get("/api/v1/admin/users/stats").param("period", "7d").with(admin())).andExpect(status().isOk())
                .andExpect(jsonPath("$.period").value("7d"))
                .andExpect(jsonPath("$.totalUsers").value(3))
                .andExpect(jsonPath("$.newUsers").value(1))
                .andExpect(jsonPath("$.disabledUsers").value(1));
        mvc.perform(get("/api/v1/admin/users/stats").with(admin())).andExpect(jsonPath("$.period").value("30d"));
        mvc.perform(get("/api/v1/admin/users/stats").param("period", "1y").with(admin()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void onlyAdminsGetIn() throws Exception {
        mvc.perform(get("/api/v1/admin/users").with(user(lan))).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mvc.perform(get("/api/v1/admin/users/stats").with(user(lan))).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/admin/users/" + minh + "/disable").with(user(lan)).contentType(APPLICATION_JSON)
                .content("{\"reason\":\"x\"}")).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/users")).andExpect(status().isUnauthorized());
        verify(keycloak, never()).setEnabled(eq(minh), anyBoolean());
    }

    private org.springframework.test.web.servlet.ResultActions disable(UUID userId, String body) throws Exception {
        return mvc.perform(post("/api/v1/admin/users/" + userId + "/disable").with(admin())
                .contentType(APPLICATION_JSON).content(body));
    }

    private RequestPostProcessor admin() {
        return authentication(new UsernamePasswordAuthenticationToken(new Actor(admin, BusinessRole.ADMIN, null), null,
                List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
    }

    private static RequestPostProcessor user(UUID userId) {
        return authentication(new UsernamePasswordAuthenticationToken(new Actor(userId, BusinessRole.USER, null), null,
                List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }

    private static BusinessException unavailable() {
        return new BusinessException(ErrorCode.IDENTITY_PROVIDER_UNAVAILABLE, "down");
    }
}
