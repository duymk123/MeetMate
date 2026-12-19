package vn.meetmate.focus.controller;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import vn.meetmate.focus.messaging.KafkaTopics;
import vn.meetmate.focus.service.FocusDataPurgeJob;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Phần focus-service của UC-FOCUS-05 và việc xóa dữ liệu theo BR-FOCUS-05. Cuộc họp mẫu dài 3720 giây, PAUSED từ giây
 * 1320 tới 1500, nên người ở trọn buổi được giám sát 3540 giây.
 */
class FocusReportApiTest extends MeetingFlowApiTest {
    private static final int GENERATED = 3725;
    private static final long DAY = Duration.ofDays(1).toSeconds();
    private static final String REPORT = "/api/v1/focus/meetings/" + MEETING + "/report";
    private static final String REASON = "Em đang chiếu video demo";

    @Autowired FocusDataPurgeJob purgeJob;

    // ---- Tạo báo cáo ----

    @Test
    void meetingEndedBuildsTheReportOfEveryMonitoredPerson() throws Exception {
        started(UNCHANGED);
        String ha = sessionId(open(HA));
        String minh = sessionId(open(MINH));
        String lan = sessionId(open(LAN));
        // Lan tạm dừng ngay tới hết họp: không có giây nào được giám sát.
        act(lan, LAN, "pause", 0);
        setTime(1000);
        raise(ha, HA, youtube(100, 360));
        raise(ha, HA, idle(260, 860));
        act(minh, MINH, "pause", 1000);
        setTime(1400);
        act(minh, MINH, "resume", 1400);
        ended();

        mvc.perform(get(REPORT).with(user(LAN))).andExpect(status().isOk())
                .andExpect(jsonPath("$.meetingId").value(MEETING.toString()))
                .andExpect(jsonPath("$.generatedAt").value(time(GENERATED).toString()))
                .andExpect(jsonPath("$.disputeDeadline").value(time(GENERATED + 7 * DAY).toString()))
                .andExpect(jsonPath("$.reviewDeadline").value(time(GENERATED + 14 * DAY).toString()))
                .andExpect(jsonPath("$.participants[*].displayName", contains("Hà", "Minh")))
                // S1 260 giây và S4 600 giây chồng nhau 100 giây: (3540 - 760) / 3540.
                .andExpect(jsonPath("$.participants[0].userId").value(HA.toString()))
                .andExpect(jsonPath("$.participants[0].monitoredSeconds").value(3540))
                .andExpect(jsonPath("$.participants[0].selfPausedSeconds").value(0))
                .andExpect(jsonPath("$.participants[0].focusRatio").value(0.785))
                .andExpect(jsonPath("$.participants[0].warningCounts.S1_OFF_MEETING_APP").value(1))
                .andExpect(jsonPath("$.participants[0].distractedSeconds.S1_OFF_MEETING_APP").value(260))
                .andExpect(jsonPath("$.participants[0].distractedSeconds.S4_IDLE_SILENT").value(600))
                .andExpect(jsonPath("$.participants[0].unavailableSignals", contains("S2_ABSENT", "S3_NOT_LOOKING")))
                .andExpect(jsonPath("$.participants[0].pendingDisputes").value(0))
                // Minh tự tạm dừng 1000 tới 1400, trong đó 80 giây cuộc họp cũng PAUSED. A2: không cảnh báo vẫn có dòng.
                .andExpect(jsonPath("$.participants[1].monitoredSeconds").value(3220))
                .andExpect(jsonPath("$.participants[1].selfPausedSeconds").value(320))
                .andExpect(jsonPath("$.participants[1].focusRatio").value(1.0))
                .andExpect(jsonPath("$.participants[1].warningCounts").isEmpty())
                .andExpect(jsonPath("$.timeline[*].signal", contains("S1_OFF_MEETING_APP", "S4_IDLE_SILENT")))
                .andExpect(jsonPath("$.timeline[0].offsetMs").value(100_000));

        JsonNode event = onlyReportReady();
        assertThat(event.get("occurredAt").asText()).isEqualTo(time(GENERATED).toString());
        assertThat(event.get("meetingId").asText()).isEqualTo(MEETING.toString());
        assertThat(event.get("teamId").asText()).isEqualTo("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
        assertThat(event.get("hostId").asText()).isEqualTo(LAN.toString());
        assertThat(event.get("meetingTitle").asText()).isEqualTo("Họp sprint 3");
        assertThat(event.get("disputeDeadline").asText()).isEqualTo(time(GENERATED + 7 * DAY).toString());
        assertThat(event.get("reviewDeadline").asText()).isEqualTo(time(GENERATED + 14 * DAY).toString());
        assertThat(event.get("participantsWithWarnings")).hasSize(1);
        assertThat(event.get("participantsWithWarnings").get(0).get("userId").asText()).isEqualTo(HA.toString());
        assertThat(event.get("participantsWithWarnings").get(0).get("warningCount").asInt()).isEqualTo(2);
    }

    @Test
    void warningsCountOnlyInsideTheMonitoredTime() throws Exception {
        started(UNCHANGED);
        String ha = sessionId(open(HA));
        setTime(1200);
        raise(ha, HA, youtube(1100, null));
        setTime(2000);
        act(ha, HA, "close", 2000);
        setTime(2720);
        open(HA);
        ended();
        // Cảnh báo 1100 tới 2000 trừ 180 giây PAUSED còn 720. Vắng 720 giây: được giám sát 3540 - 720 = 2820.
        mvc.perform(get(REPORT).with(user(LAN)))
                .andExpect(jsonPath("$.participants[0].monitoredSeconds").value(2820))
                .andExpect(jsonPath("$.participants[0].selfPausedSeconds").value(0))
                .andExpect(jsonPath("$.participants[0].distractedSeconds.S1_OFF_MEETING_APP").value(720))
                .andExpect(jsonPath("$.participants[0].focusRatio").value(0.745));
    }

    @Test
    void reportIsCreatedOnceAndUsesTheConfiguredWindows() throws Exception {
        db.update("UPDATE focus_settings SET dispute_window_days = 3, review_window_days = 5");
        try {
            started(UNCHANGED);
            ended();
            event(KafkaTopics.MEETING_ENDED, body -> body.put("messageId", UUID.randomUUID().toString()));
        } finally {
            db.update("UPDATE focus_settings SET dispute_window_days = 7, review_window_days = 7");
        }
        // Không ai mở phiên giám sát: vẫn có báo cáo, không có dòng nào.
        mvc.perform(get(REPORT).with(user(LAN))).andExpect(status().isOk())
                .andExpect(jsonPath("$.disputeDeadline").value(time(GENERATED + 3 * DAY).toString()))
                .andExpect(jsonPath("$.reviewDeadline").value(time(GENERATED + 8 * DAY).toString()))
                .andExpect(jsonPath("$.participants").isEmpty()).andExpect(jsonPath("$.timeline").isEmpty());
        assertThat(onlyReportReady().get("participantsWithWarnings")).isEmpty();
    }

    @Test
    void meetingWithoutMonitoringHasNoReport() throws Exception {
        event(KafkaTopics.MEETING_ENDED, body -> focus(body).put("enabled", false));
        assertThat(count("SELECT COUNT(*) FROM focus_reports")).isZero();
        assertThat(events(KafkaTopics.FOCUS_REPORT_READY)).isEmpty();
        expectError(get(REPORT).with(user(LAN)), 404, "NOT_FOUND");
        expectError(get(participant(HA)).with(user(LAN)), 404, "NOT_FOUND");
    }

    // ---- Quyền và trạng thái ----

    @Test
    void nothingPersonalIsVisibleToTheHostBeforeTheEnd() throws Exception {
        started(UNCHANGED);
        raiseOne();
        expectError(get(REPORT).with(user(LAN)), 409, "REPORT_NOT_READY");
        // Người có cảnh báo và người không có phiên trả giống nhau: không suy ra được ai đang bị cảnh báo.
        expectError(get(participant(HA)).with(user(LAN)), 409, "REPORT_NOT_READY");
        expectError(get(participant(MINH)).with(user(LAN)), 409, "REPORT_NOT_READY");
    }

    @Test
    void onlyTheHostSeesTheReport() throws Exception {
        started(UNCHANGED);
        open(MINH);
        raiseOne();
        ended();
        for (String path : new String[]{REPORT, participant(HA)}) {
            expectError(get(path).with(user(HA)), 403, "FORBIDDEN");
            expectError(get(path).with(user(MINH)), 403, "FORBIDDEN");
            expectError(get(path).with(user(UUID.randomUUID())), 404, "NOT_FOUND");
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
        }
    }

    @Test
    void hostOpensOnePersonWithTheDispute() throws Exception {
        started(UNCHANGED);
        open(MINH);
        String warning = raiseOne();
        ended();
        dispute(warning);

        mvc.perform(get(participant(HA)).with(user(LAN))).andExpect(status().isOk())
                .andExpect(jsonPath("$.meetingTitle").value("Họp sprint 3"))
                .andExpect(jsonPath("$.userId").value(HA.toString()))
                .andExpect(jsonPath("$.report.pendingDisputes").value(1))
                .andExpect(jsonPath("$.warnings", hasSize(1)))
                .andExpect(jsonPath("$.warnings[0].status").value("DISPUTED"))
                .andExpect(jsonPath("$.warnings[0].catalogItemName").value("YouTube"))
                .andExpect(jsonPath("$.warnings[0].dispute.reason").value(REASON));
        mvc.perform(get(participant(MINH)).with(user(LAN))).andExpect(status().isOk())
                .andExpect(jsonPath("$.warnings").isEmpty());
        mvc.perform(get(REPORT).with(user(LAN))).andExpect(jsonPath("$.participants[0].pendingDisputes").value(1))
                .andExpect(jsonPath("$.timeline[0].dispute.reason").value(REASON));
        expectError(get(participant(UUID.randomUUID())).with(user(LAN)), 404, "NOT_FOUND");
    }

    @Test
    void dismissedWarningStaysOnTheTimelineButNotInTheNumbers() throws Exception {
        started(UNCHANGED);
        String warning = raiseOne();
        ended();
        dispute(warning);
        mvc.perform(body(post("/api/v1/focus/warnings/" + warning + "/dispute-resolution"),
                Map.of("decision", "DISMISS")).with(user(LAN))).andExpect(status().isOk());
        mvc.perform(get(REPORT).with(user(LAN))).andExpect(jsonPath("$.participants[0].focusRatio").value(1.0))
                .andExpect(jsonPath("$.participants[0].warningCounts").isEmpty())
                .andExpect(jsonPath("$.timeline[0].status").value("DISMISSED"));
    }

    // ---- BR-FOCUS-05: xóa khi hết hạn ----

    @Test
    void purgeKeepsOnlyTheAnonymousSummary() throws Exception {
        started(UNCHANGED);
        String ha = sessionId(open(HA));
        String minh = sessionId(open(MINH));
        setTime(1000);
        raise(ha, HA, youtube(100, 808));
        String pending = raise(ha, HA, idle(808, 1000));
        act(minh, MINH, "pause", 1000);
        act(minh, MINH, "resume", 1000);
        ended();
        dispute(pending);

        setTime(GENERATED + 14 * DAY - 1);
        purgeJob.purgeDue();
        assertThat(count("SELECT COUNT(*) FROM focus_warnings")).isEqualTo(2);

        setTime(GENERATED + 14 * DAY);
        purgeJob.purgeDue();
        for (String table : new String[]{"focus_sessions", "focus_self_pauses", "focus_warnings", "warning_disputes",
                "focus_participant_reports"}) {
            assertThat(count("SELECT COUNT(*) FROM " + table)).as(table).isZero();
        }
        // Giải trình chưa xử lý bị bỏ khỏi số liệu: Hà mất 708 trên 3540 giây, còn 0,8; Minh 1.
        expectError(get(REPORT).with(user(LAN)), 410, "FOCUS_REPORT_EXPIRED")
                .andExpect(jsonPath("$.anonymousSummary.monitoredParticipants").value(2))
                .andExpect(jsonPath("$.anonymousSummary.averageFocusRatio").value(0.9))
                .andExpect(jsonPath("$.anonymousSummary.warningCounts.S1_OFF_MEETING_APP").value(1))
                .andExpect(jsonPath("$.anonymousSummary.warningCounts.S4_IDLE_SILENT").doesNotExist());
        expectError(get(participant(HA)).with(user(LAN)), 410, "FOCUS_REPORT_EXPIRED")
                .andExpect(jsonPath("$.anonymousSummary").doesNotExist());
        expectError(get("/api/v1/focus/me/meetings/" + MEETING).with(user(HA)), 410, "FOCUS_REPORT_EXPIRED");
        expectError(get(REPORT).with(user(HA)), 404, "NOT_FOUND");

        // Chạy lại không tính lại số liệu từ bảng đã trống.
        setTime(GENERATED + 15 * DAY);
        purgeJob.purgeDue();
        expectError(get(REPORT).with(user(LAN)), 410, "FOCUS_REPORT_EXPIRED")
                .andExpect(jsonPath("$.anonymousSummary.monitoredParticipants").value(2));
        assertThat(count("SELECT COUNT(*) FROM focus_reports WHERE purged_at = '2026-12-29 04:00:05'")).isEqualTo(1);
    }

    @Test
    void purgeOfAMeetingNobodyJoinedHasNoAverage() throws Exception {
        event(KafkaTopics.MEETING_ENDED, UNCHANGED);
        setTime(15 * DAY);
        purgeJob.purgeDue();
        expectError(get(REPORT).with(user(LAN)), 410, "FOCUS_REPORT_EXPIRED")
                .andExpect(jsonPath("$.anonymousSummary.monitoredParticipants").value(0))
                .andExpect(jsonPath("$.anonymousSummary.averageFocusRatio").doesNotExist());
    }

    /** Hà có một cảnh báo YouTube 260 giây. */
    private String raiseOne() throws Exception {
        String ha = sessionId(open(HA));
        setTime(1000);
        return raise(ha, HA, youtube(100, 360));
    }

    private void dispute(String warning) throws Exception {
        mvc.perform(body(post("/api/v1/focus/warnings/" + warning + "/disputes"), Map.of("reason", REASON))
                .with(user(HA))).andExpect(status().isCreated());
    }

    private void ended() throws Exception {
        setTime(GENERATED);
        event(KafkaTopics.MEETING_ENDED, UNCHANGED);
    }

    private static String participant(UUID userId) {
        return REPORT + "/participants/" + userId;
    }

    private JsonNode onlyReportReady() throws Exception {
        assertThat(events(KafkaTopics.FOCUS_REPORT_READY)).hasSize(1);
        return events(KafkaTopics.FOCUS_REPORT_READY).getFirst();
    }
}
