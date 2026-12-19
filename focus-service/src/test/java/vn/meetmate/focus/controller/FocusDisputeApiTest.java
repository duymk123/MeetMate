package vn.meetmate.focus.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import vn.meetmate.focus.common.Actor;
import vn.meetmate.focus.common.BusinessRole;
import vn.meetmate.focus.messaging.OutboxPublisher;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** UC-FOCUS-06, 07, 08: chạy qua HTTP, service và schema thật trên H2 với dữ liệu chèn sẵn. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:focusdispute;MODE=MySQL;DB_CLOSE_DELAY=-1;TIME ZONE=UTC", "spring.datasource.username=sa",
        "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=none", "spring.flyway.enabled=false",
        "meetmate.kafka.listener-auto-startup=false"})
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class FocusDisputeApiTest {
    private static final String ME = "/api/v1/focus/me/meetings";
    private static final String REASON = "Em mở tài liệu thiết kế trên trình duyệt để trình bày";
    /** Cuộc họp dài 3000 giây, kết thúc một ngày trước. */
    private static final Instant ENDED = Instant.now().truncatedTo(ChronoUnit.SECONDS).minus(Duration.ofDays(1));
    private static final Instant STARTED = ENDED.minusSeconds(3000);

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    @MockitoBean OutboxPublisher publisher;

    private final UUID host = UUID.randomUUID();
    private final UUID ha = UUID.randomUUID();
    private final UUID minh = UUID.randomUUID();
    private UUID meeting;
    private UUID haSession;

    @BeforeAll
    void schema() throws Exception {
        FocusTestSchema.create(db);
    }

    @BeforeEach
    void endedMeetingWithHaAndMinh() {
        for (String table : List.of("outbox_events", "warning_disputes", "focus_warnings", "focus_self_pauses",
                "focus_sessions", "focus_participant_reports", "focus_reports", "meeting_focus_policies")) {
            db.update("DELETE FROM " + table);
        }
        meeting = insertMeeting("Họp sprint 3", STARTED, ENDED);
        haSession = insertSession(meeting, ha, "Hà", ENDED);
        insertSession(meeting, minh, "Minh", ENDED);
    }

    // ---- UC-FOCUS-06 ----

    @Test
    void listsMyMeetingsNewestFirstWithoutDismissedWarnings() throws Exception {
        insertReport(Duration.ofDays(6), Duration.ofDays(13));
        insertWarning(haSession, ha, "S1_OFF_MEETING_APP", 100, 360, "RAISED");
        insertWarning(haSession, ha, "S4_IDLE_SILENT", 400, 900, "DISMISSED");
        UUID live = insertMeeting("Họp đang diễn ra", Instant.now().minusSeconds(60), null);
        insertSession(live, ha, "Hà", null);
        UUID notMine = insertMeeting("Họp của người khác", STARTED, ENDED);
        insertSession(notMine, minh, "Minh", ENDED);

        mvc.perform(get(ME).with(user(ha))).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].meetingId", contains(live.toString(), meeting.toString())))
                .andExpect(jsonPath("$.content[0].endedAt").isEmpty())
                .andExpect(jsonPath("$.content[0].warningCount").value(0))
                .andExpect(jsonPath("$.content[0].disputeDeadline").isEmpty())
                .andExpect(jsonPath("$.content[1].meetingTitle").value("Họp sprint 3"))
                .andExpect(jsonPath("$.content[1].endedAt").value(ENDED.toString()))
                .andExpect(jsonPath("$.content[1].warningCount").value(1))
                .andExpect(jsonPath("$.content[1].disputeDeadline").isNotEmpty())
                .andExpect(jsonPath("$.page.totalElements").value(2));
        mvc.perform(get(ME).param("page", "1").param("size", "1").with(user(ha))).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].meetingId", contains(meeting.toString())))
                .andExpect(jsonPath("$.page.totalPages").value(2));
        for (String size : List.of("0", "101")) {
            expectError(get(ME).param("size", size).with(user(ha)), 400, "VALIDATION_ERROR");
        }
        mvc.perform(get(ME)).andExpect(status().isUnauthorized());
    }

    @Test
    void detailShowsOnlyMyReportAndWarnings() throws Exception {
        insertReport(Duration.ofDays(6), Duration.ofDays(13));
        insertParticipantReport(3000, "0.747");
        UUID second = insertWarning(haSession, ha, "S4_IDLE_SILENT", 260, 860, "RAISED");
        UUID first = disputed("S1_OFF_MEETING_APP", 100, 360);
        insertWarning(minhSession(), minh, "S1_OFF_MEETING_APP", 10, 400, "RAISED");

        mvc.perform(get(ME + "/" + meeting).with(user(ha))).andExpect(status().isOk())
                .andExpect(jsonPath("$.meetingTitle").value("Họp sprint 3"))
                .andExpect(jsonPath("$.userId").value(ha.toString()))
                .andExpect(jsonPath("$.report.displayName").value("Hà"))
                .andExpect(jsonPath("$.report.monitoredSeconds").value(3000))
                .andExpect(jsonPath("$.report.focusRatio").value(0.747))
                .andExpect(jsonPath("$.report.warningCounts.S1_OFF_MEETING_APP").value(1))
                .andExpect(jsonPath("$.report.unavailableSignals", contains("S2_ABSENT")))
                .andExpect(jsonPath("$.report.pendingDisputes").value(1))
                .andExpect(jsonPath("$.disputeDeadline").isNotEmpty())
                .andExpect(jsonPath("$.warnings[*].warningId", contains(first.toString(), second.toString())))
                .andExpect(jsonPath("$.warnings[0].appCategory").value("VIDEO"))
                .andExpect(jsonPath("$.warnings[0].catalogItemName").value("YouTube"))
                .andExpect(jsonPath("$.warnings[0].durationSeconds").value(260))
                .andExpect(jsonPath("$.warnings[0].offsetMs").value(100_000))
                .andExpect(jsonPath("$.warnings[0].dispute.reason").value(REASON))
                .andExpect(jsonPath("$.warnings[0].dispute.decision").isEmpty())
                .andExpect(jsonPath("$.warnings[1].catalogItemKey").isEmpty())
                .andExpect(jsonPath("$.warnings[1].dispute").isEmpty());
        // Chủ trì không có phiên giám sát của riêng mình: dữ liệu của người khác xem qua API báo cáo (UC-FOCUS-05).
        expectError(get(ME + "/" + meeting).with(user(host)), 404, "NOT_FOUND");
    }

    @Test
    void detailDuringTheMeetingHasNoReport() throws Exception {
        UUID live = insertMeeting("Họp đang diễn ra", STARTED, null);
        UUID session = insertSession(live, ha, "Hà", null);
        insertWarning(live, session, ha, "S4_IDLE_SILENT", 0, null, "RAISED");

        mvc.perform(get(ME + "/" + live).with(user(ha))).andExpect(status().isOk())
                .andExpect(jsonPath("$.report").isEmpty())
                .andExpect(jsonPath("$.disputeDeadline").isEmpty())
                .andExpect(jsonPath("$.warnings[0].endedAt").isEmpty())
                .andExpect(jsonPath("$.warnings[0].durationSeconds").isEmpty());
    }

    @Test
    void detailIsNotFoundForOutsidersAndGoneAfterPurge() throws Exception {
        insertReport(Duration.ofDays(6), Duration.ofDays(13));
        expectError(get(ME + "/" + meeting).with(user(UUID.randomUUID())), 404, "NOT_FOUND");
        expectError(get(ME + "/" + UUID.randomUUID()).with(user(ha)), 404, "NOT_FOUND");

        db.update("DELETE FROM focus_sessions");
        db.update("UPDATE focus_reports SET anonymous_summary = JSON_OBJECT(), purged_at = ?", at(Instant.now()));
        expectError(get(ME + "/" + meeting).with(user(ha)), 410, "FOCUS_REPORT_EXPIRED");
        mvc.perform(get(ME).with(user(ha))).andExpect(status().isOk()).andExpect(jsonPath("$.content").isEmpty());
    }

    @Test
    void ownerAcknowledgesOnce() throws Exception {
        UUID warning = insertWarning(haSession, ha, "S1_OFF_MEETING_APP", 100, 360, "RAISED");
        expectError(acknowledge(warning, minh), 404, "NOT_FOUND");
        expectError(acknowledge(UUID.randomUUID(), ha), 404, "NOT_FOUND");

        mvc.perform(acknowledge(warning, ha)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACKNOWLEDGED"))
                .andExpect(jsonPath("$.catalogItemName").value("YouTube"));
        assertThat(count("SELECT COUNT(*) FROM focus_warnings WHERE acknowledged_at IS NOT NULL")).isEqualTo(1);
        expectError(acknowledge(warning, ha), 409, "INVALID_STATE");
        assertThat(outboxCount()).isZero();
    }

    // ---- UC-FOCUS-07 ----

    @Test
    void disputeMovesWarningAndWritesOutboxWithoutTheReason() throws Exception {
        insertReport(Duration.ofDays(6), Duration.ofDays(13));
        for (String from : List.of("RAISED", "ACKNOWLEDGED")) {
            db.update("DELETE FROM outbox_events");
            UUID warning = insertWarning(haSession, ha, "S1_OFF_MEETING_APP", 100, 360, from);
            mvc.perform(dispute(warning, ha, "  " + REASON + "\n")).andExpect(status().isCreated())
                    .andExpect(jsonPath("$.status").value("DISPUTED"))
                    .andExpect(jsonPath("$.dispute.reason").value(REASON))
                    .andExpect(jsonPath("$.dispute.submittedAt").isNotEmpty())
                    .andExpect(jsonPath("$.dispute.decision").isEmpty());
            assertThat(statusOf(warning)).isEqualTo("DISPUTED");

            JsonNode event = onlyEvent("focus.warning-disputed", warning);
            assertThat(event.get("meetingId").asText()).isEqualTo(meeting.toString());
            assertThat(event.get("hostId").asText()).isEqualTo(host.toString());
            assertThat(event.get("userId").asText()).isEqualTo(ha.toString());
            assertThat(event.get("displayName").asText()).isEqualTo("Hà");
            assertThat(event.get("meetingTitle").asText()).isEqualTo("Họp sprint 3");
            assertThat(Instant.parse(event.get("reviewDeadline").asText())).isAfter(Instant.now());
            assertThat(event.toString()).doesNotContain("tài liệu thiết kế");
        }
    }

    @Test
    void disputeIsAcceptedOnlyOncePerWarning() throws Exception {
        insertReport(Duration.ofDays(6), Duration.ofDays(13));
        UUID warning = insertWarning(haSession, ha, "S1_OFF_MEETING_APP", 100, 360, "RAISED");
        mvc.perform(dispute(warning, ha, REASON)).andExpect(status().isCreated());
        expectError(dispute(warning, ha, REASON), 409, "DISPUTE_ALREADY_EXISTS");
        db.update("UPDATE focus_warnings SET status = 'UPHELD'");
        expectError(dispute(warning, ha, REASON), 409, "DISPUTE_ALREADY_EXISTS");
        assertThat(outboxCount()).isEqualTo(1);
    }

    @Test
    void disputeNeedsAReportAndAnOpenWindow() throws Exception {
        UUID warning = insertWarning(haSession, ha, "S1_OFF_MEETING_APP", 100, 360, "RAISED");
        expectError(dispute(warning, ha, REASON), 409, "INVALID_STATE");
        insertReport(Duration.ofMinutes(-1), Duration.ofDays(7));
        expectError(dispute(warning, ha, REASON), 409, "DISPUTE_WINDOW_CLOSED");
        expectError(dispute(warning, minh, REASON), 404, "NOT_FOUND");
        assertThat(statusOf(warning)).isEqualTo("RAISED");
        assertThat(outboxCount()).isZero();
    }

    @Test
    void disputeReasonIsTenToOneThousandCharacters() throws Exception {
        insertReport(Duration.ofDays(6), Duration.ofDays(13));
        UUID warning = insertWarning(haSession, ha, "S1_OFF_MEETING_APP", 100, 360, "RAISED");
        // Emoji dài hai đơn vị UTF-16: năm emoji chỉ là năm ký tự.
        for (String reason : List.of("ngắn quá", "    chín chữ    ", "😀".repeat(5), "a".repeat(1001))) {
            expectError(dispute(warning, ha, reason), 400, "VALIDATION_ERROR")
                    .andExpect(jsonPath("$.fieldErrors[0].field").value("reason"));
        }
        expectError(body(post(path(warning, "disputes")), Map.of()).with(user(ha)), 400, "VALIDATION_ERROR");
        mvc.perform(dispute(warning, ha, "ế".repeat(1000))).andExpect(status().isCreated());
    }

    // ---- UC-FOCUS-08 ----

    @Test
    void dismissRecalculatesTheReport() throws Exception {
        insertReport(Duration.ofDays(6), Duration.ofDays(13));
        insertParticipantReport(3000, "0.747");
        UUID s1 = disputed("S1_OFF_MEETING_APP", 100, 360);
        insertWarning(haSession, ha, "S4_IDLE_SILENT", 260, 860, "RAISED");

        mvc.perform(resolve(s1, host, "DISMISS", "Đúng là em đang trình bày")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DISMISSED"))
                .andExpect(jsonPath("$.dispute.reason").value(REASON))
                .andExpect(jsonPath("$.dispute.decision").value("DISMISS"))
                .andExpect(jsonPath("$.dispute.response").value("Đúng là em đang trình bày"))
                .andExpect(jsonPath("$.dispute.resolvedAt").isNotEmpty());

        // Còn S4 600 giây trên 3000 giây.
        mvc.perform(get(ME + "/" + meeting).with(user(ha)))
                .andExpect(jsonPath("$.report.focusRatio").value(0.8))
                .andExpect(jsonPath("$.report.monitoredSeconds").value(3000))
                .andExpect(jsonPath("$.report.warningCounts.S1_OFF_MEETING_APP").doesNotExist())
                .andExpect(jsonPath("$.report.warningCounts.S4_IDLE_SILENT").value(1))
                .andExpect(jsonPath("$.report.distractedSeconds.S4_IDLE_SILENT").value(600));
        JsonNode event = onlyEvent("focus.dispute-resolved", s1);
        assertThat(event.get("userId").asText()).isEqualTo(ha.toString());
        assertThat(event.get("meetingTitle").asText()).isEqualTo("Họp sprint 3");
        assertThat(event.get("decision").asText()).isEqualTo("DISMISSED");
        assertThat(event.get("resolvedBy").asText()).isEqualTo(host.toString());
        assertThat(event.toString()).doesNotContain("trình bày");
    }

    @Test
    void recalculationSkipsSelfPausesAndMeetingPauses() throws Exception {
        // Tự tạm dừng 500 đến 600; cuộc họp PAUSED 700 đến 800 và từ 2990 tới hết: còn 2790 giây được giám sát.
        db.update("INSERT INTO focus_self_pauses (id, session_id, paused_at, resumed_at) VALUES (?, ?, ?, ?)",
                UUID.randomUUID().toString(), haSession.toString(), offset(500), offset(600));
        db.update("UPDATE meeting_focus_policies SET meeting_pauses = ? FORMAT JSON WHERE meeting_id = ?",
                "[{\"pausedAtMs\": 700000, \"resumedAtMs\": 800000}, {\"pausedAtMs\": 2990000, \"resumedAtMs\": null}]",
                meeting.toString());
        insertReport(Duration.ofDays(6), Duration.ofDays(13));
        insertParticipantReport(2790, "0.500");
        UUID s1 = disputed("S1_OFF_MEETING_APP", 1000, 1200);
        insertWarning(haSession, ha, "S4_IDLE_SILENT", 400, 900, "RAISED");

        mvc.perform(resolve(s1, host, "DISMISS", null)).andExpect(status().isOk())
                .andExpect(jsonPath("$.dispute.response").isEmpty());
        // S4 còn 100 + 100 + 100 giây; (2790 - 300) / 2790 = 0,892.
        mvc.perform(get(ME + "/" + meeting).with(user(ha)))
                .andExpect(jsonPath("$.report.distractedSeconds.S4_IDLE_SILENT").value(300))
                .andExpect(jsonPath("$.report.focusRatio").value(0.892));
    }

    @Test
    void upholdKeepsTheReport() throws Exception {
        insertReport(Duration.ofDays(-1), Duration.ofDays(6));
        insertParticipantReport(3000, "0.913");
        UUID warning = disputed("S1_OFF_MEETING_APP", 100, 360);

        mvc.perform(resolve(warning, host, "UPHOLD", "   ")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UPHELD"))
                .andExpect(jsonPath("$.dispute.decision").value("UPHOLD"))
                .andExpect(jsonPath("$.dispute.response").isEmpty());
        mvc.perform(get(ME + "/" + meeting).with(user(ha)))
                .andExpect(jsonPath("$.report.focusRatio").value(0.913))
                .andExpect(jsonPath("$.report.warningCounts.S1_OFF_MEETING_APP").value(1))
                .andExpect(jsonPath("$.report.pendingDisputes").value(0));
        assertThat(onlyEvent("focus.dispute-resolved", warning).get("decision").asText()).isEqualTo("UPHELD");
        expectError(resolve(warning, host, "DISMISS", null), 409, "INVALID_STATE");
        assertThat(outboxCount()).isEqualTo(1);
    }

    @Test
    void onlyTheHostResolves() throws Exception {
        insertReport(Duration.ofDays(6), Duration.ofDays(13));
        UUID warning = disputed("S1_OFF_MEETING_APP", 100, 360);
        expectError(resolve(warning, ha, "DISMISS", null), 403, "FORBIDDEN");
        expectError(resolve(warning, minh, "DISMISS", null), 403, "FORBIDDEN");
        expectError(resolve(warning, UUID.randomUUID(), "DISMISS", null), 404, "NOT_FOUND");
        expectError(resolve(UUID.randomUUID(), host, "DISMISS", null), 404, "NOT_FOUND");
        assertThat(statusOf(warning)).isEqualTo("DISPUTED");
        assertThat(outboxCount()).isZero();
    }

    @Test
    void resolvingNeedsADisputeAnOpenWindowAndAValidBody() throws Exception {
        insertReport(Duration.ofDays(-8), Duration.ofMinutes(-1));
        UUID raised = insertWarning(haSession, ha, "S4_IDLE_SILENT", 400, 900, "RAISED");
        expectError(resolve(raised, host, "UPHOLD", null), 409, "INVALID_STATE");
        UUID warning = disputed("S1_OFF_MEETING_APP", 100, 360);
        expectError(resolve(warning, host, "DISMISS", null), 409, "DISPUTE_REVIEW_CLOSED");
        // Hết hạn xử lý nhưng chưa xóa thì vẫn xem được.
        mvc.perform(get(ME + "/" + meeting).with(user(ha))).andExpect(status().isOk())
                .andExpect(jsonPath("$.warnings.length()").value(2));

        expectError(resolve(warning, host, "UPHELD", null), 400, "VALIDATION_ERROR");
        expectError(resolve(warning, host, "UPHOLD", "a".repeat(501)), 400, "VALIDATION_ERROR");
        expectError(body(post(path(warning, "dispute-resolution")), Map.of()).with(user(host)), 400,
                "VALIDATION_ERROR");
    }

    @Test
    void parallelDismissalsOfOnePersonBothCount() throws Exception {
        insertReport(Duration.ofDays(6), Duration.ofDays(13));
        insertParticipantReport(3000, "0.747");
        List<UUID> both = List.of(disputed("S1_OFF_MEETING_APP", 100, 360), disputed("S4_IDLE_SILENT", 260, 860));
        CyclicBarrier barrier = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            List<Future<Integer>> results = pool.invokeAll(both.stream().<Callable<Integer>>map(id -> () -> {
                barrier.await();
                return mvc.perform(resolve(id, host, "DISMISS", null)).andReturn().getResponse().getStatus();
            }).toList());
            for (Future<Integer> result : results) {
                assertThat(result.get()).isEqualTo(200);
            }
        }
        mvc.perform(get(ME + "/" + meeting).with(user(ha)))
                .andExpect(jsonPath("$.report.focusRatio").value(1.0))
                .andExpect(jsonPath("$.report.warningCounts").isEmpty());
    }

    // ---- Request ----

    private static RequestPostProcessor user(UUID id) {
        return authentication(new UsernamePasswordAuthenticationToken(new Actor(id, BusinessRole.USER, null), null,
                List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }

    private static String path(UUID warning, String action) {
        return "/api/v1/focus/warnings/" + warning + "/" + action;
    }

    private MockHttpServletRequestBuilder body(MockHttpServletRequestBuilder request, Map<String, ?> body)
            throws Exception {
        return request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body));
    }

    private static MockHttpServletRequestBuilder acknowledge(UUID warning, UUID actor) {
        return post(path(warning, "acknowledge")).with(user(actor));
    }

    private MockHttpServletRequestBuilder dispute(UUID warning, UUID actor, String reason) throws Exception {
        return body(post(path(warning, "disputes")), Map.of("reason", reason)).with(user(actor));
    }

    private MockHttpServletRequestBuilder resolve(UUID warning, UUID actor, String decision, String response)
            throws Exception {
        Map<String, String> fields = response == null ? Map.of("decision", decision)
                : Map.of("decision", decision, "response", response);
        return body(post(path(warning, "dispute-resolution")), fields).with(user(actor));
    }

    private ResultActions expectError(MockHttpServletRequestBuilder request, int status, String code)
            throws Exception {
        return mvc.perform(request).andExpect(status().is(status)).andExpect(jsonPath("$.code").value(code));
    }

    // ---- Dữ liệu ----

    private UUID insertMeeting(String title, Instant started, Instant ended) {
        UUID id = UUID.randomUUID();
        db.update("""
                INSERT INTO meeting_focus_policies (meeting_id, team_id, host_id, meeting_title, meeting_started_at,
                  meeting_ended_at, meeting_status, enabled, level, camera_enabled, enabled_signals, thresholds,
                  app_exceptions, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, TRUE, 'MEDIUM', FALSE, JSON_ARRAY('S1_OFF_MEETING_APP', 'S4_IDLE_SILENT'),
                  JSON_OBJECT(), JSON_ARRAY(), CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6))
                """, id.toString(), UUID.randomUUID().toString(), host.toString(), title, at(started), at(ended),
                ended == null ? "LIVE" : "ENDED");
        return id;
    }

    private UUID insertSession(UUID meetingId, UUID userId, String name, Instant closed) {
        UUID id = UUID.randomUUID();
        db.update("""
                INSERT INTO focus_sessions (id, meeting_id, user_id, display_name, status, unavailable_signals,
                  opened_at, last_activated_at, closed_at, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, JSON_ARRAY(), ?, ?, ?, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6))
                """, id.toString(), meetingId.toString(), userId.toString(), name,
                closed == null ? "ACTIVE" : "CLOSED", at(STARTED), at(STARTED), at(closed));
        return id;
    }

    private UUID minhSession() {
        return UUID.fromString(db.queryForObject("SELECT id FROM focus_sessions WHERE user_id = ?", String.class,
                minh.toString()));
    }

    private UUID insertWarning(UUID session, UUID userId, String signal, long from, long to, String status) {
        return insertWarning(meeting, session, userId, signal, from, to, status);
    }

    private UUID insertWarning(UUID meetingId, UUID session, UUID userId, String signal, long from, Long to,
                               String status) {
        UUID id = UUID.randomUUID();
        boolean s1 = signal.startsWith("S1");
        db.update("""
                INSERT INTO focus_warnings (id, session_id, meeting_id, user_id, client_event_id, signal_type,
                  app_category, catalog_item_key, started_at, ended_at, offset_ms, confidence, status, created_at,
                  updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0.9, ?, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6))
                """, id.toString(), session.toString(), meetingId.toString(), userId.toString(),
                UUID.randomUUID().toString(), signal, s1 ? "VIDEO" : null, s1 ? "youtube" : null, offset(from),
                to == null ? null : offset(to), from * 1000, status);
        return id;
    }

    /** Cảnh báo của Hà đã có giải trình, chờ chủ trì xử lý. */
    private UUID disputed(String signal, long from, long to) {
        UUID id = insertWarning(haSession, ha, signal, from, to, "DISPUTED");
        db.update("""
                INSERT INTO warning_disputes (warning_id, meeting_id, user_id, reason, submitted_at, created_at,
                  updated_at)
                VALUES (?, ?, ?, ?, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6))
                """, id.toString(), meeting.toString(), ha.toString(), REASON);
        return id;
    }

    private void insertReport(Duration untilDispute, Duration untilReview) {
        Instant now = Instant.now();
        db.update("""
                INSERT INTO focus_reports (meeting_id, generated_at, dispute_deadline, review_deadline, created_at,
                  updated_at)
                VALUES (?, ?, ?, ?, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6))
                """, meeting.toString(), at(now.minus(Duration.ofDays(20))), at(now.plus(untilDispute)),
                at(now.plus(untilReview)));
    }

    /** Báo cáo của Hà, đang tính một cảnh báo S1 dài 260 giây. */
    private void insertParticipantReport(int monitoredSeconds, String ratio) {
        db.update("""
                INSERT INTO focus_participant_reports (id, meeting_id, user_id, display_name, monitored_seconds,
                  self_paused_seconds, focus_ratio, warning_counts, distracted_seconds, unavailable_signals, created_at)
                VALUES (?, ?, ?, 'Hà', ?, 0, ?, JSON_OBJECT('S1_OFF_MEETING_APP': 1),
                  JSON_OBJECT('S1_OFF_MEETING_APP': 260), JSON_ARRAY('S2_ABSENT'), CURRENT_TIMESTAMP(6))
                """, UUID.randomUUID().toString(), meeting.toString(), ha.toString(), monitoredSeconds, ratio);
    }

    private static LocalDateTime offset(long seconds) {
        return at(STARTED.plusSeconds(seconds));
    }

    /** Cột DATETIME(6) lưu giờ UTC. */
    private static LocalDateTime at(Instant instant) {
        return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private String statusOf(UUID warning) {
        return db.queryForObject("SELECT status FROM focus_warnings WHERE id = ?", String.class, warning.toString());
    }

    private int count(String sql) {
        return db.queryForObject(sql, Integer.class);
    }

    private int outboxCount() {
        return count("SELECT COUNT(*) FROM outbox_events");
    }

    private JsonNode onlyEvent(String type, UUID key) throws Exception {
        Map<String, Object> row = db.queryForMap(
                "SELECT event_type, aggregate_id, CAST(payload AS VARCHAR) AS payload FROM outbox_events");
        assertThat(row).containsEntry("event_type", type).containsEntry("aggregate_id", key.toString());
        JsonNode payload = json.readTree(row.get("payload").toString());
        // Cột JSON của H2 có thể trả chuỗi JSON bọc thêm một lớp nháy.
        JsonNode event = payload.isTextual() ? json.readTree(payload.asText()) : payload;
        assertThat(event.get("eventType").asText()).isEqualTo(type);
        assertThat(event.get("warningId").asText()).isEqualTo(key.toString());
        return event;
    }
}
