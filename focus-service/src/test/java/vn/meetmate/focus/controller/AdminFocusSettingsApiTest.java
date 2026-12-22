package vn.meetmate.focus.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import vn.meetmate.focus.common.Actor;
import vn.meetmate.focus.common.BusinessRole;
import vn.meetmate.focus.messaging.KafkaTopics;
import vn.meetmate.focus.messaging.MeetingEventsListener;
import vn.meetmate.focus.messaging.OutboxPublisher;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** UC-ADM-03 phần ngưỡng, UC-ADM-04 phần hạn giải trình. Mỗi test đọc trạng thái hiện tại trước khi sửa. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:adminsettings;MODE=MySQL;DB_CLOSE_DELAY=-1;TIME ZONE=UTC",
        "spring.datasource.username=sa", "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=none",
        "spring.flyway.enabled=false", "meetmate.kafka.listener-auto-startup=false"})
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AdminFocusSettingsApiTest {
    private static final String SETTINGS = "/api/v1/admin/focus/settings";
    private static final UUID ADMIN = UUID.fromString("99999999-9999-4999-8999-999999999999");

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    @Autowired MeetingEventsListener listener;
    @MockitoBean OutboxPublisher publisher;

    @BeforeAll
    void schema() throws Exception {
        FocusTestSchema.create(db);
    }

    private static RequestPostProcessor as(UUID id, BusinessRole role) {
        return authentication(new UsernamePasswordAuthenticationToken(new Actor(id, role, null), null,
                List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }

    private static RequestPostProcessor admin() {
        return as(ADMIN, BusinessRole.ADMIN);
    }

    private ObjectNode current() throws Exception {
        String body = mvc.perform(get(SETTINGS).with(admin())).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return (ObjectNode) json.readTree(body);
    }

    /** Đọc cấu hình hiện tại, sửa theo change, gửi lại. */
    private ResultActions save(Consumer<ObjectNode> change) throws Exception {
        ObjectNode body = current();
        change.accept(body);
        return mvc.perform(put(SETTINGS).with(admin()).contentType(MediaType.APPLICATION_JSON)
                .content(body.toString()));
    }

    private static ObjectNode threshold(ObjectNode body, String level, String signal) {
        return (ObjectNode) body.path("levels").path(level).path(signal);
    }

    private int auditCount() {
        return db.queryForObject("SELECT COUNT(*) FROM admin_audit_logs WHERE action = 'SETTINGS_UPDATED'",
                Integer.class);
    }

    private void meetingStarted(UUID meetingId) throws Exception {
        ObjectNode event = (ObjectNode) json.readTree(
                Files.readString(Path.of("..", "docs", "kafka", "samples", "meeting.started.json")));
        event.put("messageId", UUID.randomUUID().toString());
        event.put("meetingId", meetingId.toString());
        listener.onMessage(new ConsumerRecord<>(KafkaTopics.MEETING_STARTED, 0, 0, meetingId.toString(),
                event.toString()));
    }

    private void meetingEnded(UUID meetingId) throws Exception {
        ObjectNode event = (ObjectNode) json.readTree(
                Files.readString(Path.of("..", "docs", "kafka", "samples", "meeting.ended.json")));
        event.put("messageId", UUID.randomUUID().toString());
        event.put("meetingId", meetingId.toString());
        listener.onMessage(new ConsumerRecord<>(KafkaTopics.MEETING_ENDED, 0, 0, meetingId.toString(),
                event.toString()));
    }

    /** Từ lúc tạo báo cáo tới hạn giải trình, và từ hạn giải trình tới hạn chủ trì xử lý. */
    private List<Duration> windows(UUID meetingId) {
        return db.queryForObject(
                "SELECT generated_at, dispute_deadline, review_deadline FROM focus_reports WHERE meeting_id = ?",
                (row, index) -> {
                    Instant generated = row.getTimestamp(1).toInstant();
                    Instant dispute = row.getTimestamp(2).toInstant();
                    Instant review = row.getTimestamp(3).toInstant();
                    return List.of(Duration.between(generated, dispute), Duration.between(dispute, review));
                }, meetingId.toString());
    }

    private JsonNode lockedThresholds(UUID meetingId) throws Exception {
        return json.readTree(db.queryForObject(
                "SELECT thresholds FROM meeting_focus_policies WHERE meeting_id = ?", String.class,
                meetingId.toString()));
    }

    @Test
    void returnsSeededThresholdsAndWindows() throws Exception {
        mvc.perform(get(SETTINGS).with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.levels.LIGHT.S4_IDLE_SILENT.nudgeAfterSeconds").value(600))
                .andExpect(jsonPath("$.levels.STRICT.S2_ABSENT.warnAfterSeconds").exists())
                .andExpect(jsonPath("$.levels.MEDIUM.S1_OFF_MEETING_APP.nudgeAfterSeconds").exists())
                .andExpect(jsonPath("$.disputeWindowDays").isNumber())
                .andExpect(jsonPath("$.reviewWindowDays").isNumber())
                .andExpect(jsonPath("$.version").isNumber());
    }

    @Test
    void savesOnlyChangesWritesAuditAndKeepsCatalogVersion() throws Exception {
        ObjectNode before = current();
        long version = before.path("version").asLong();
        int catalogVersion = db.queryForObject("SELECT catalog_version FROM focus_settings", Integer.class);
        int strictNudge = threshold(before, "STRICT", "S3_NOT_LOOKING").path("nudgeAfterSeconds").asInt();
        int review = before.path("reviewWindowDays").asInt() == 10 ? 11 : 10;
        int audits = auditCount();

        save(body -> {
            threshold(body, "STRICT", "S3_NOT_LOOKING").put("nudgeAfterSeconds", strictNudge == 20 ? 25 : 20);
            body.put("reviewWindowDays", review);
        })
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reviewWindowDays").value(review))
                .andExpect(jsonPath("$.version").value(version + 1))
                .andExpect(jsonPath("$.updatedBy").value(ADMIN.toString()))
                .andExpect(jsonPath("$.updatedAt").isNotEmpty());

        assertThat(auditCount()).isEqualTo(audits + 1);
        assertThat(db.queryForObject("SELECT review_window_days FROM focus_settings", Integer.class)).isEqualTo(review);
        JsonNode details = json.readTree(db.queryForObject("""
                SELECT details FROM admin_audit_logs WHERE action = 'SETTINGS_UPDATED'
                ORDER BY created_at DESC LIMIT 1""", String.class));
        assertThat(db.queryForObject("""
                SELECT admin_id FROM admin_audit_logs WHERE action = 'SETTINGS_UPDATED'
                ORDER BY created_at DESC LIMIT 1""", String.class)).isEqualTo(ADMIN.toString());
        // Chỉ phần đã đổi: một ngưỡng của một mức và hạn xử lý.
        assertThat(details.path("before").path("levels").size()).isEqualTo(1);
        assertThat(details.path("before").path("levels").path("STRICT").size()).isEqualTo(1);
        assertThat(details.path("before").path("levels").path("STRICT").path("S3_NOT_LOOKING")
                .path("nudgeAfterSeconds").asInt()).isEqualTo(strictNudge);
        assertThat(details.path("after").path("levels").path("STRICT").path("S3_NOT_LOOKING")
                .path("nudgeAfterSeconds").asInt()).isEqualTo(strictNudge == 20 ? 25 : 20);
        assertThat(details.path("before").has("reviewWindowDays")).isTrue();
        assertThat(details.path("after").has("disputeWindowDays")).isFalse();
        assertThat(db.queryForObject("SELECT catalog_version FROM focus_settings", Integer.class))
                .isEqualTo(catalogVersion);

        // Gửi lại đúng như đang lưu: không tăng version, không ghi nhật ký.
        save(body -> { }).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(version + 1));
        assertThat(auditCount()).isEqualTo(audits + 1);
    }

    @Test
    void rejectsIncompleteOutOfRangeAndUnorderedThresholds() throws Exception {
        long version = current().path("version").asLong();
        save(body -> {
            ((ObjectNode) body.path("levels")).remove("LIGHT");
            ((ObjectNode) body.path("levels").path("MEDIUM")).remove("S4_IDLE_SILENT");
            threshold(body, "MEDIUM", "S1_OFF_MEETING_APP").put("nudgeAfterSeconds", 9);
            threshold(body, "MEDIUM", "S2_ABSENT").put("warnAfterSeconds", 1801);
            threshold(body, "MEDIUM", "S3_NOT_LOOKING").remove("warnAfterSeconds");
        })
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors[*].field", containsInAnyOrder("levels.LIGHT",
                        "levels.MEDIUM.S4_IDLE_SILENT", "levels.MEDIUM.S1_OFF_MEETING_APP.nudgeAfterSeconds",
                        "levels.MEDIUM.S2_ABSENT.warnAfterSeconds", "levels.MEDIUM.S3_NOT_LOOKING.warnAfterSeconds")))
                .andExpect(jsonPath("$.fieldErrors[*].code",
                        containsInAnyOrder("NOT_NULL", "NOT_NULL", "MIN", "MAX", "NOT_NULL")));

        // Chặt dài hơn Vừa, Vừa dài hơn Nhẹ: báo ở mức ngắn hơn của cặp sai thứ tự.
        save(body -> {
            int medium = threshold(body, "MEDIUM", "S1_OFF_MEETING_APP").path("nudgeAfterSeconds").asInt();
            threshold(body, "STRICT", "S1_OFF_MEETING_APP").put("nudgeAfterSeconds", medium + 1);
            int light = threshold(body, "LIGHT", "S4_IDLE_SILENT").path("warnAfterSeconds").asInt();
            threshold(body, "MEDIUM", "S4_IDLE_SILENT").put("warnAfterSeconds", light + 1);
            threshold(body, "STRICT", "S4_IDLE_SILENT").put("warnAfterSeconds", 10);
        })
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[*].field", containsInAnyOrder(
                        "levels.STRICT.S1_OFF_MEETING_APP.nudgeAfterSeconds",
                        "levels.MEDIUM.S4_IDLE_SILENT.warnAfterSeconds")))
                .andExpect(jsonPath("$.fieldErrors[*].code", containsInAnyOrder("LEVEL_ORDER", "LEVEL_ORDER")));

        // Bằng nhau giữa các mức thì được, ở cả hai ngưỡng.
        save(body -> {
            int medium = threshold(body, "MEDIUM", "S2_ABSENT").path("warnAfterSeconds").asInt();
            threshold(body, "STRICT", "S2_ABSENT").put("warnAfterSeconds", medium);
            int mediumNudge = threshold(body, "MEDIUM", "S2_ABSENT").path("nudgeAfterSeconds").asInt();
            threshold(body, "STRICT", "S2_ABSENT").put("nudgeAfterSeconds", mediumNudge);
        }).andExpect(status().isOk());

        // S2, S3 được cảnh báo cùng lúc với nhắc (0 giây); S1, S4 thì không.
        save(body -> {
            for (String level : List.of("LIGHT", "MEDIUM", "STRICT")) {
                threshold(body, level, "S2_ABSENT").put("nudgeAfterSeconds", 10).put("warnAfterSeconds", 0);
                threshold(body, level, "S3_NOT_LOOKING").put("nudgeAfterSeconds", 10).put("warnAfterSeconds", 0);
            }
        }).andExpect(status().isOk()).andExpect(jsonPath("$.levels.MEDIUM.S2_ABSENT.warnAfterSeconds").value(0));
        save(body -> {
            threshold(body, "STRICT", "S1_OFF_MEETING_APP").put("warnAfterSeconds", 0);
            threshold(body, "STRICT", "S2_ABSENT").put("nudgeAfterSeconds", 0);
        })
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[*].field", containsInAnyOrder(
                        "levels.STRICT.S1_OFF_MEETING_APP.warnAfterSeconds",
                        "levels.STRICT.S2_ABSENT.nudgeAfterSeconds")));

        save(body -> body.put("disputeWindowDays", 2))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("disputeWindowDays"));
        save(body -> body.put("reviewWindowDays", 15))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("reviewWindowDays"));
        save(body -> body.remove("version"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("version"));
        save(body -> ((ObjectNode) body.path("levels")).set("EXTREME", body.path("levels").path("LIGHT")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        assertThat(current().path("version").asLong()).isEqualTo(version + 2);
    }

    @Test
    void staleVersionIsRejected() throws Exception {
        save(body -> {
            body.put("version", body.path("version").asLong() - 1);
            body.put("disputeWindowDays", body.path("disputeWindowDays").asInt() == 3 ? 4 : 3);
        })
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_UPDATE"));
    }

    @Test
    void startedMeetingsKeepTheirLockedThresholds() throws Exception {
        UUID before = UUID.randomUUID();
        meetingStarted(before);
        int locked = lockedThresholds(before).path("S1_OFF_MEETING_APP").path("warnAfterSeconds").asInt();
        int changed = locked == 100 ? 110 : 100;
        save(body -> {
            threshold(body, "MEDIUM", "S1_OFF_MEETING_APP").put("warnAfterSeconds", changed);
            threshold(body, "STRICT", "S1_OFF_MEETING_APP").put("warnAfterSeconds", 60);
            threshold(body, "LIGHT", "S1_OFF_MEETING_APP").put("warnAfterSeconds", 240);
        }).andExpect(status().isOk());

        UUID after = UUID.randomUUID();
        meetingStarted(after);
        assertThat(lockedThresholds(before).path("S1_OFF_MEETING_APP").path("warnAfterSeconds").asInt())
                .isEqualTo(locked);
        assertThat(lockedThresholds(after).path("S1_OFF_MEETING_APP").path("warnAfterSeconds").asInt())
                .isEqualTo(changed);
    }

    /** UC-ADM-04 bước 3: hạn tính lúc tạo báo cáo, nên báo cáo đã có giữ hạn cũ. */
    @Test
    void reportsCreatedAfterSavingUseTheNewWindows() throws Exception {
        ObjectNode saved = current();
        Duration oldDispute = Duration.ofDays(saved.path("disputeWindowDays").asInt());
        Duration oldReview = Duration.ofDays(saved.path("reviewWindowDays").asInt());
        UUID before = UUID.randomUUID();
        meetingEnded(before);
        assertThat(windows(before)).containsExactly(oldDispute, oldReview);

        int dispute = oldDispute.toDays() == 10 ? 11 : 10;
        int review = oldReview.toDays() == 3 ? 4 : 3;
        save(body -> {
            body.put("disputeWindowDays", dispute);
            body.put("reviewWindowDays", review);
        }).andExpect(status().isOk());

        UUID after = UUID.randomUUID();
        meetingEnded(after);
        assertThat(windows(before)).containsExactly(oldDispute, oldReview);
        assertThat(windows(after)).containsExactly(Duration.ofDays(dispute), Duration.ofDays(review));
    }

    @Test
    void onlyAdminsGetIn() throws Exception {
        RequestPostProcessor user = as(UUID.randomUUID(), BusinessRole.USER);
        mvc.perform(get(SETTINGS).with(user)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mvc.perform(put(SETTINGS).with(user).contentType(MediaType.APPLICATION_JSON).content(current().toString()))
                .andExpect(status().isForbidden());
        mvc.perform(get(SETTINGS)).andExpect(status().isUnauthorized());
    }
}
