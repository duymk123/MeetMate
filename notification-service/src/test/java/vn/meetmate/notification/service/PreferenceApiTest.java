package vn.meetmate.notification.service;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import vn.meetmate.notification.client.UserProfiles;
import vn.meetmate.notification.common.Actor;
import vn.meetmate.notification.common.BusinessRole;
import vn.meetmate.notification.common.NotificationType;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** MINH-34 (UC-NOTI-03): GET, PUT /api/v1/notifications/preferences. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:preferenceapi;MODE=MySQL;DB_CLOSE_DELAY=-1", "spring.datasource.username=sa",
        "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=none", "spring.flyway.enabled=false",
        "meetmate.kafka.listener-auto-startup=false", "meetmate.mail.dispatch-delay-ms=3600000",
        "meetmate.reminders.scan-delay-ms=3600000", "meetmate.cleanup.cron=-"})
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PreferenceApiTest {
    static final UUID LAN = UUID.fromString("11111111-1111-4111-8111-111111111111");
    static final UUID MINH = UUID.fromString("22222222-2222-4222-8222-222222222222");
    static final String PATH = "/api/v1/notifications/preferences";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired RecipientEmails recipients;
    @MockitoBean UserProfiles profiles;
    @MockitoBean JavaMailSender mail;

    @BeforeAll
    void schema() throws IOException {
        NotificationTestSupport.createSchema(db);
    }

    @BeforeEach
    void clean() {
        NotificationTestSupport.clear(db);
    }

    @Test
    void defaultsCoverEveryTypeWithoutStoredRows() throws Exception {
        int types = NotificationType.values().length;
        mvc.perform(get(PATH).with(user(LAN))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(types)))
                .andExpect(jsonPath("$.items[0].type").value("TEAM_INVITED"))
                .andExpect(jsonPath("$.items[0].email").value(true))
                .andExpect(jsonPath("$.items[?(@.type == 'TEAM_MEMBER_JOINED')].email").value(false))
                .andExpect(jsonPath("$.items[?(@.type == 'TASK_DUE_SOON')].email").value(true))
                .andExpect(jsonPath("$.items[?(@.type == 'MINUTES_DRAFT_READY')].osNotification").value(true));
        assertThat(rows()).isZero();
    }

    @Test
    void savesOnlyChangedTypesAndOnlyDifferencesFromDefault() throws Exception {
        mvc.perform(put(PATH).with(user(LAN)).contentType(MediaType.APPLICATION_JSON).content("""
                        {"items": [
                          {"type": "TASK_DUE_SOON", "email": false, "osNotification": true},
                          {"type": "TEAM_MEMBER_JOINED", "email": true, "osNotification": false},
                          {"type": "MEETING_SCHEDULED", "email": true, "osNotification": true}
                        ]}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(NotificationType.values().length)))
                .andExpect(jsonPath("$.items[?(@.type == 'TASK_DUE_SOON')].email").value(false))
                .andExpect(jsonPath("$.items[?(@.type == 'TEAM_MEMBER_JOINED')].email").value(true))
                .andExpect(jsonPath("$.items[?(@.type == 'TEAM_MEMBER_JOINED')].osNotification").value(false));
        // MEETING_SCHEDULED bằng mặc định nên không có dòng.
        assertThat(db.queryForList("SELECT type FROM notification_preferences ORDER BY type", String.class))
                .containsExactly("TASK_DUE_SOON", "TEAM_MEMBER_JOINED");
        // Consumer đọc cùng bảng.
        assertThat(recipients.wants(LAN, NotificationType.TASK_DUE_SOON)).isFalse();
        assertThat(recipients.wants(LAN, NotificationType.TEAM_MEMBER_JOINED)).isTrue();
        assertThat(recipients.wants(MINH, NotificationType.TASK_DUE_SOON)).isTrue();

        // Lần sau chỉ gửi một loại: loại khác giữ nguyên; trở về mặc định thì xóa dòng.
        mvc.perform(put(PATH).with(user(LAN)).contentType(MediaType.APPLICATION_JSON).content("""
                        {"items": [{"type": "TASK_DUE_SOON", "email": true, "osNotification": true}]}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.type == 'TEAM_MEMBER_JOINED')].email").value(true));
        assertThat(db.queryForList("SELECT type FROM notification_preferences", String.class))
                .containsExactly("TEAM_MEMBER_JOINED");
        // Người khác không bị ảnh hưởng.
        mvc.perform(get(PATH).with(user(MINH)))
                .andExpect(jsonPath("$.items[?(@.type == 'TEAM_MEMBER_JOINED')].email").value(false));
    }

    @Test
    void rejectsInvalidRequestsWithoutSavingAnything() throws Exception {
        for (String body : List.of(
                "{\"items\": [{\"type\": \"TEAM_INVITED\", \"email\": false, \"osNotification\": true}]}",
                "{\"items\": [{\"type\": \"TASK_DONE\", \"email\": true, \"osNotification\": true},"
                        + " {\"type\": \"TASK_DONE\", \"email\": false, \"osNotification\": true}]}",
                "{\"items\": [{\"type\": \"NO_SUCH_TYPE\", \"email\": true, \"osNotification\": true}]}",
                "{\"items\": [{\"type\": \"TASK_DONE\", \"email\": true}]}",
                "{}")) {
            mvc.perform(put(PATH).with(user(LAN)).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
        assertThat(rows()).isZero();
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
    }

    private int rows() {
        return db.queryForObject("SELECT COUNT(*) FROM notification_preferences", Integer.class);
    }

    private static RequestPostProcessor user(UUID userId) {
        return authentication(new UsernamePasswordAuthenticationToken(new Actor(userId, BusinessRole.USER, null), null,
                List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }
}
