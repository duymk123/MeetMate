package vn.meetmate.focus.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import vn.meetmate.focus.client.MeetingClient.Participant;
import vn.meetmate.focus.common.ErrorCode;
import vn.meetmate.focus.exception.BusinessException;
import vn.meetmate.focus.messaging.KafkaTopics;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** UC-FOCUS-01 và phần focus-service của UC-FOCUS-02. */
class FocusSessionApiTest extends MeetingFlowApiTest {

    // ---- UC-FOCUS-01: khóa chính sách ----

    @Test
    void listenerUsesTheServiceConsumerGroup() {
        // Mặc định Spring Kafka lấy id của listener làm group; events.md yêu cầu meetmate-<service>.
        assertThat(listeners.getListenerContainer("meeting-events").getGroupId()).isEqualTo("meetmate-focus");
    }

    @Test
    void meetingStartedLocksThePolicyOnce() throws Exception {
        started(UNCHANGED);
        started(UNCHANGED);

        Map<String, Object> row = db.queryForMap("SELECT * FROM meeting_focus_policies");
        assertThat(row).containsEntry("meeting_id", MEETING.toString()).containsEntry("host_id", LAN.toString())
                .containsEntry("team_id", "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa")
                .containsEntry("meeting_title", "Họp sprint 3").containsEntry("meeting_status", "LIVE")
                .containsEntry("enabled", true).containsEntry("level", "MEDIUM")
                .containsEntry("camera_enabled", false);
        open(HA).andExpect(status().isCreated())
                .andExpect(jsonPath("$.policy.meetingId").value(MEETING.toString()))
                .andExpect(jsonPath("$.policy.level").value("MEDIUM"))
                .andExpect(jsonPath("$.policy.cameraEnabled").value(false))
                .andExpect(jsonPath("$.policy.enabledSignals", contains("S1_OFF_MEETING_APP", "S4_IDLE_SILENT")))
                .andExpect(jsonPath("$.policy.thresholds.S1_OFF_MEETING_APP.nudgeAfterSeconds").value(60))
                .andExpect(jsonPath("$.policy.thresholds.S1_OFF_MEETING_APP.warnAfterSeconds").value(120))
                .andExpect(jsonPath("$.policy.thresholds.S4_IDLE_SILENT.nudgeAfterSeconds").value(300))
                .andExpect(jsonPath("$.policy.appExceptions", contains("figma")))
                .andExpect(jsonPath("$.catalogVersion").value(1));
    }

    @Test
    void cameraMeetingEnablesAllSignalsWithTheThresholdsOfItsLevel() throws Exception {
        started(body -> focus(body).put("cameraEnabled", true).put("level", "STRICT"));

        open(HA).andExpect(status().isCreated())
                .andExpect(jsonPath("$.policy.level").value("STRICT"))
                .andExpect(jsonPath("$.policy.enabledSignals",
                        contains("S1_OFF_MEETING_APP", "S2_ABSENT", "S3_NOT_LOOKING", "S4_IDLE_SILENT")))
                .andExpect(jsonPath("$.policy.thresholds.S2_ABSENT.nudgeAfterSeconds").value(30));
    }

    @Test
    void meetingWithoutMonitoringKeepsARowToRefuseSessions() throws Exception {
        started(body -> focus(body).put("enabled", false));

        assertThat(count("SELECT COUNT(*) FROM meeting_focus_policies WHERE enabled = FALSE")).isEqualTo(1);
        expectError(openRequest(HA), 409, "FOCUS_NOT_ENABLED");
    }

    // ---- UC-FOCUS-02: mở phiên ----

    @Test
    void openingCreatesOneSessionAndRepeatingReturnsIt() throws Exception {
        started(UNCHANGED);
        setTime(10);
        String first = sessionId(open(HA).andExpect(status().isCreated())
                .andExpect(jsonPath("$.session.meetingId").value(MEETING.toString()))
                .andExpect(jsonPath("$.session.userId").value(HA.toString()))
                .andExpect(jsonPath("$.session.status").value("ACTIVE"))
                // clientStartedAt sớm hơn một giờ: openedAt vẫn là giờ server.
                .andExpect(jsonPath("$.session.openedAt").value(time(10).toString()))
                .andExpect(jsonPath("$.session.closedAt").isEmpty())
                .andExpect(jsonPath("$.session.unavailableSignals", contains("S2_ABSENT", "S3_NOT_LOOKING"))));
        setTime(20);
        String second = sessionId(open(HA).andExpect(status().isOk())
                .andExpect(jsonPath("$.session.openedAt").value(time(10).toString())));

        assertThat(second).isEqualTo(first);
        assertThat(session(HA)).containsEntry("display_name", "Hà").containsEntry("app_version", "0.1.0");
        // Mở lặp không đổi số người nên chỉ có một message.
        List<JsonNode> live = liveStatus();
        assertThat(live).hasSize(1);
        assertThat(live.getFirst().get("meetingId").asText()).isEqualTo(MEETING.toString());
        assertThat(live.getFirst().get("hostId").asText()).isEqualTo(LAN.toString());
        assertThat(live.getFirst().get("monitoredCount").asInt()).isEqualTo(1);
        assertThat(live.getFirst().get("distractedCount").asInt()).isZero();
        assertThat(live.getFirst().get("sequence").asInt()).isEqualTo(1);
        assertThat(live.getFirst().toString()).doesNotContain(HA.toString());
    }

    @Test
    void openingIsRefusedWithoutASession() throws Exception {
        // meeting.started chưa tới: desktop thử lại sau.
        expectError(openRequest(HA), 409, "INVALID_STATE");
        started(UNCHANGED);

        participant(HA, "Hà", "REMOVED", "LIVE", true);
        expectError(openRequest(HA), 404, "NOT_FOUND");
        participant(HA, "Hà", "REMOVED", "ENDED", true);
        expectError(openRequest(HA), 404, "NOT_FOUND");
        for (String state : List.of("INVITED", "LEFT")) {
            participant(HA, "Hà", state, "LIVE", true);
            expectError(openRequest(HA), 409, "INVALID_STATE");
        }
        for (String state : List.of("PAUSED", "ENDED")) {
            participant(HA, "Hà", "JOINED", state, true);
            expectError(openRequest(HA), 409, "INVALID_STATE");
        }
        participant(HA, "Hà", "JOINED", "LIVE", false);
        expectError(openRequest(HA), 409, "CONSENT_REQUIRED");

        UUID stranger = UUID.randomUUID();
        doThrow(new BusinessException(ErrorCode.NOT_FOUND, "Meeting not found"))
                .when(meetings).getParticipant(MEETING, stranger);
        expectError(openRequest(stranger), 404, "NOT_FOUND");
        doThrow(new BusinessException(ErrorCode.MEETING_SERVICE_UNAVAILABLE, "Meeting service unavailable"))
                .when(meetings).getParticipant(MEETING, MINH);
        expectError(openRequest(MINH), 503, "MEETING_SERVICE_UNAVAILABLE");

        mvc.perform(body(post(SESSIONS), openBody())).andExpect(status().isUnauthorized());
        assertThat(count("SELECT COUNT(*) FROM focus_sessions")).isZero();
        assertThat(liveStatus()).isEmpty();
    }

    @Test
    void invalidBodiesAre400() throws Exception {
        started(UNCHANGED);
        for (Consumer<ObjectNode> change : List.<Consumer<ObjectNode>>of(
                body -> body.remove("meetingId"),
                body -> body.remove("clientStartedAt"),
                body -> body.putArray("unavailableSignals").add("S5_VOICE"),
                body -> body.putArray("unavailableSignals").addNull(),
                body -> body.put("appVersion", "1".repeat(31)))) {
            ObjectNode body = openBody();
            change.accept(body);
            expectError(body(post(SESSIONS), body).with(user(HA)), 400, "VALIDATION_ERROR");
        }
        String session = sessionId(open(HA));
        for (String action : List.of("pause", "resume", "close")) {
            expectError(body(post(SESSIONS + "/" + session + "/" + action), json.createObjectNode()).with(user(HA)),
                    400, "VALIDATION_ERROR");
        }
        expectError(body(patch(SESSIONS + "/" + session), json.createObjectNode()).with(user(HA)), 400,
                "VALIDATION_ERROR");
        assertThat(session(HA)).containsEntry("status", "ACTIVE");
    }

    @Test
    void parallelOpensCreateOneSession() throws Exception {
        started(UNCHANGED);
        CyclicBarrier barrier = new CyclicBarrier(4);
        List<Integer> statuses = new ArrayList<>();
        try (var pool = Executors.newFixedThreadPool(4)) {
            Callable<Integer> task = () -> {
                MockHttpServletRequestBuilder request = openRequest(HA);
                barrier.await();
                return mvc.perform(request).andReturn().getResponse().getStatus();
            };
            for (Future<Integer> result : pool.invokeAll(List.of(task, task, task, task))) {
                statuses.add(result.get());
            }
        }
        assertThat(statuses).containsExactlyInAnyOrder(201, 200, 200, 200);
        assertThat(count("SELECT COUNT(*) FROM focus_sessions")).isEqualTo(1);
        assertThat(liveStatus()).hasSize(1);
    }

    // ---- UC-FOCUS-02: trong lúc họp ----

    @Test
    void pauseResumeCloseAddUpTheSeconds() throws Exception {
        started(UNCHANGED);
        String ha = sessionId(open(HA));
        open(MINH);
        setTime(100);
        act(ha, HA, "pause", 100).andExpect(status().isOk())
                .andExpect(jsonPath("$.sessionId").value(ha)).andExpect(jsonPath("$.status").value("SELF_PAUSED"));
        setTime(130);
        act(ha, HA, "resume", 130).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACTIVE"));
        setTime(200);
        act(ha, HA, "pause", 200);
        setTime(260);
        act(ha, HA, "close", 250).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CLOSED"))
                .andExpect(jsonPath("$.closedAt").value(time(250).toString()));

        // 100 + 70 giây được giám sát, 30 + 50 giây tự tạm dừng; đóng lúc đang tạm dừng thì đóng luôn khoảng đó.
        assertThat(session(HA)).containsEntry("monitored_seconds", 170).containsEntry("self_paused_seconds", 80)
                .containsEntry("close_reason", "CLIENT_CLOSED");
        assertThat(pauses()).containsExactly("SELF 100-130", "SELF 200-250");
        assertThat(monitoredCounts()).containsExactly(1, 2, 1, 2, 1);
        assertThat(liveStatus()).extracting(event -> event.get("sequence").asInt()).containsExactly(1, 2, 3, 4, 5);

        setTime(300);
        act(ha, HA, "close", 300).andExpect(status().isOk())
                .andExpect(jsonPath("$.closedAt").value(time(250).toString()));
        assertThat(liveStatus()).hasSize(5);
    }

    @Test
    void wrongStatesAre409AndOtherPeoplesSessionsAre404() throws Exception {
        started(UNCHANGED);
        String ha = sessionId(open(HA));
        expectError(actRequest(ha, HA, "resume", 1), 409, "INVALID_STATE");
        act(ha, HA, "pause", 1).andExpect(status().isOk());
        expectError(actRequest(ha, HA, "pause", 2), 409, "INVALID_STATE");
        for (String action : List.of("pause", "resume", "close")) {
            expectError(actRequest(ha, MINH, action, 3), 404, "NOT_FOUND");
            expectError(actRequest(UUID.randomUUID().toString(), HA, action, 3), 404, "NOT_FOUND");
        }
        expectError(signals(ha, MINH, List.of()), 404, "NOT_FOUND");
        act(ha, HA, "close", 4).andExpect(status().isOk());
        expectError(actRequest(ha, HA, "pause", 5), 409, "INVALID_STATE");
        expectError(actRequest(ha, HA, "resume", 5), 409, "INVALID_STATE");
    }

    @Test
    void skewedClientClockNeverCreatesNegativeOrFutureSpans() throws Exception {
        started(UNCHANGED);
        setTime(50);
        String ha = sessionId(open(HA));
        setTime(100);
        // Đồng hồ máy chậm một giờ: kéo về lúc mở phiên.
        act(ha, HA, "pause", -3600).andExpect(status().isOk());
        setTime(150);
        // Đồng hồ máy nhanh một giờ: kéo về giờ server.
        act(ha, HA, "resume", 3750).andExpect(status().isOk());
        setTime(170);
        act(ha, HA, "pause", 170).andExpect(status().isOk());
        setTime(180);
        // Tiếp tục với mốc sớm hơn lúc tạm dừng: khoảng tạm dừng dài 0 giây, không âm.
        act(ha, HA, "resume", 100).andExpect(status().isOk());
        act(ha, HA, "close", 100).andExpect(jsonPath("$.closedAt").value(time(170).toString()));

        assertThat(pauses()).containsExactly("SELF 50-150", "SELF 170-170");
        assertThat(session(HA)).containsEntry("monitored_seconds", 20).containsEntry("self_paused_seconds", 100);
    }

    @Test
    void clientReportsSignalsItCannotRead() throws Exception {
        started(UNCHANGED);
        String ha = sessionId(open(HA));
        mvc.perform(signals(ha, HA, List.of("S3_NOT_LOOKING", "S1_OFF_MEETING_APP", "S3_NOT_LOOKING")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unavailableSignals", contains("S1_OFF_MEETING_APP", "S3_NOT_LOOKING")));
        mvc.perform(signals(ha, HA, List.of())).andExpect(status().isOk())
                .andExpect(jsonPath("$.unavailableSignals").isEmpty());
        expectError(signals(ha, HA, List.of("KEYLOGGER")), 400, "VALIDATION_ERROR");
        assertThat(liveStatus()).hasSize(1);
    }

    @Test
    void closingEndsOpenWarnings() throws Exception {
        started(UNCHANGED);
        String ha = sessionId(open(HA));
        UUID early = insertWarning(ha, HA, 100, null);
        UUID ended = insertWarning(ha, HA, 20, 60);
        // Tín hiệu bắt đầu sau mốc đóng vì đồng hồ lệch: không được có ended_at trước started_at.
        UUID late = insertWarning(ha, HA, 290, null);
        setTime(300);
        act(ha, HA, "close", 280).andExpect(status().isOk());

        assertThat(endedAt(early)).isEqualTo(local(280));
        assertThat(endedAt(ended)).isEqualTo(local(60));
        assertThat(endedAt(late)).isEqualTo(local(290));
        JsonNode last = liveStatus().getLast();
        assertThat(last.get("distractedCount").asInt()).isZero();
        assertThat(last.get("monitoredCount").asInt()).isZero();
    }

    // ---- Rời phòng, vào lại ----

    @Test
    void participantLeftClosesTheSessionAtOccurredAt() throws Exception {
        started(UNCHANGED);
        String ha = sessionId(open(HA));
        open(MINH);
        UUID warning = insertWarning(ha, HA, 100, null);
        setTime(2600);
        // Message mẫu: Hà mất kết nối lúc 03:40:00, tức giây 2520.
        left(UNCHANGED);
        left(UNCHANGED);

        assertThat(session(HA)).containsEntry("status", "CLOSED").containsEntry("close_reason", "PARTICIPANT_LEFT")
                .containsEntry("monitored_seconds", 2520);
        assertThat(endedAt(warning)).isEqualTo(local(2520));
        assertThat(session(MINH)).containsEntry("status", "ACTIVE");
        assertThat(monitoredCounts()).containsExactly(1, 2, 1);
        // Desktop gọi đóng sau đó: giữ mốc và lý do đã ghi.
        act(ha, HA, "close", 2600).andExpect(jsonPath("$.closedAt").value(time(2520).toString()));
        assertThat(session(HA)).containsEntry("close_reason", "PARTICIPANT_LEFT");
    }

    @Test
    void participantLeftWithNothingOpenIsIgnored() throws Exception {
        // Đến trước cả meeting.started, rồi một lần nữa khi người đó không có phiên.
        left(UNCHANGED);
        started(UNCHANGED);
        open(MINH);
        left(body -> body.put("messageId", UUID.randomUUID().toString()));
        assertThat(session(MINH)).containsEntry("status", "ACTIVE");
        assertThat(liveStatus()).hasSize(1);
    }

    @Test
    void rejoiningReopensTheSessionAndRecordsTheAbsence() throws Exception {
        started(UNCHANGED);
        String ha = sessionId(open(HA));
        setTime(100);
        act(ha, HA, "close", 100);
        setTime(400);
        participant(HA, "Hà Trần", "JOINED", "LIVE", true);
        assertThat(sessionId(open(HA).andExpect(status().isOk())
                .andExpect(jsonPath("$.session.status").value("ACTIVE"))
                .andExpect(jsonPath("$.session.openedAt").value(time(0).toString()))
                .andExpect(jsonPath("$.session.closedAt").isEmpty()))).isEqualTo(ha);
        assertThat(session(HA)).containsEntry("close_reason", null).containsEntry("display_name", "Hà Trần");

        // participant.left của lần rời trước tới muộn: phiên đã mở lại vẫn mở.
        left(body -> body.put("occurredAt", time(100).toString()));
        assertThat(session(HA)).containsEntry("status", "ACTIVE");

        setTime(450);
        act(ha, HA, "close", 450);
        assertThat(pauses()).containsExactly("ABSENT 100-400");
        assertThat(session(HA)).containsEntry("monitored_seconds", 150).containsEntry("self_paused_seconds", 0);
        assertThat(monitoredCounts()).containsExactly(1, 0, 1, 0);
    }

    @Test
    void leavingWhileTheSessionIsBeingOpenedStillClosesIt() throws Exception {
        started(UNCHANGED);
        setTime(10);
        // meeting-service trả JOINED, rồi người đó rời ở giây 11, trước khi focus-service ghi phiên ở giây 12.
        doAnswer(call -> {
            setTime(12);
            return new Participant(HA, "Hà", "JOINED", "LIVE", true);
        }).when(meetings).getParticipant(MEETING, HA);
        open(HA).andExpect(status().isCreated());
        left(body -> body.put("occurredAt", time(11).toString()));
        assertThat(session(HA)).containsEntry("status", "CLOSED").containsEntry("monitored_seconds", 1);
    }

    // ---- Kết thúc họp ----

    @Test
    void meetingEndedClosesEverySessionWithoutLiveStatus() throws Exception {
        started(UNCHANGED);
        String ha = sessionId(open(HA));
        String minh = sessionId(open(MINH));
        String lan = sessionId(open(LAN));
        UUID warning = insertWarning(ha, HA, 3000, null);
        setTime(1000);
        act(minh, MINH, "pause", 1000);
        act(lan, LAN, "close", 1000);
        int before = liveStatus().size();
        setTime(3725);
        event(KafkaTopics.MEETING_ENDED, UNCHANGED);

        // endedAt của message mẫu là giây 3720.
        assertThat(session(HA)).containsEntry("status", "CLOSED").containsEntry("close_reason", "MEETING_ENDED")
                .containsEntry("monitored_seconds", 3720);
        assertThat(session(MINH)).containsEntry("status", "CLOSED").containsEntry("monitored_seconds", 1000)
                .containsEntry("self_paused_seconds", 2720);
        assertThat(session(LAN)).containsEntry("close_reason", "CLIENT_CLOSED")
                .containsEntry("monitored_seconds", 1000);
        assertThat(endedAt(warning)).isEqualTo(local(3720));
        assertThat(liveStatus()).hasSize(before);

        assertThat(endedMeetings()).isEqualTo(1);
        JsonNode pauses = unwrap(db.queryForObject(
                "SELECT CAST(meeting_pauses AS VARCHAR) FROM meeting_focus_policies", String.class));
        assertThat(pauses).hasSize(1);
        assertThat(pauses.get(0).get("pausedAtMs").asLong()).isEqualTo(1_320_000);
        assertThat(pauses.get(0).get("resumedAtMs").asLong()).isEqualTo(1_500_000);
        // meeting-service có thể còn trả LIVE trong tích tắc: chính sách đã ENDED vẫn chặn.
        expectError(openRequest(HA), 409, "INVALID_STATE");
    }

    @Test
    void meetingEndedBeforeStartedIsNotReopenedByTheLateStart() throws Exception {
        event(KafkaTopics.MEETING_ENDED, UNCHANGED);
        started(UNCHANGED);
        assertThat(endedMeetings()).isEqualTo(1);
        expectError(openRequest(HA), 409, "INVALID_STATE");
        // Message kết thúc khác messageId cũng không đổi mốc đã ghi.
        event(KafkaTopics.MEETING_ENDED, body -> body.put("messageId", UUID.randomUUID().toString())
                .put("endedAt", time(9999).toString()));
        assertThat(endedMeetings()).isEqualTo(1);
    }

    // ---- Dữ liệu ----

    private UUID insertWarning(String session, UUID userId, long from, Integer to) {
        UUID id = UUID.randomUUID();
        db.update("""
                INSERT INTO focus_warnings (id, session_id, meeting_id, user_id, client_event_id, signal_type,
                  started_at, ended_at, offset_ms, confidence, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, 'S4_IDLE_SILENT', ?, ?, ?, 0.9, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6))
                """, id.toString(), session, MEETING.toString(), userId.toString(), UUID.randomUUID().toString(),
                local(from), to == null ? null : local(to), from * 1000);
        return id;
    }

    private LocalDateTime endedAt(UUID warning) {
        return db.queryForObject("SELECT ended_at FROM focus_warnings WHERE id = ?", LocalDateTime.class,
                warning.toString());
    }

    /** Các khoảng không được giám sát, dạng "SELF 100-130" tính bằng giây từ lúc bắt đầu họp. */
    private List<String> pauses() {
        return db.query("SELECT kind, paused_at, resumed_at FROM focus_self_pauses ORDER BY paused_at",
                (row, index) -> row.getString("kind") + " " + second(row.getObject("paused_at", LocalDateTime.class))
                        + "-" + second(row.getObject("resumed_at", LocalDateTime.class)));
    }

    private static long second(LocalDateTime value) {
        return value.toEpochSecond(ZoneOffset.UTC) - STARTED.getEpochSecond();
    }

    /** Số cuộc họp ENDED đúng mốc endedAt của message mẫu. */
    private int endedMeetings() {
        return count("SELECT COUNT(*) FROM meeting_focus_policies "
                + "WHERE meeting_status = 'ENDED' AND meeting_ended_at = '2026-12-15 04:00:00'");
    }

    private List<Integer> monitoredCounts() throws Exception {
        return liveStatus().stream().map(event -> event.get("monitoredCount").asInt()).toList();
    }
}
