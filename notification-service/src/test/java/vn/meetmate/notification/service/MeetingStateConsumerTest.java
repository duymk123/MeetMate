package vn.meetmate.notification.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import vn.meetmate.notification.client.UserProfiles;
import vn.meetmate.notification.messaging.InvalidEventException;
import vn.meetmate.notification.messaging.MeetingEventsListener;
import vn.meetmate.notification.messaging.TranscriptEventsListener;
import vn.meetmate.notification.realtime.MeetingStateMessage;
import vn.meetmate.notification.realtime.TranscriptSegmentMessage;

import java.io.IOException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * MINH-18 (UC-MEET-06) và MINH-19 (UC-TRANS-01 bước 8) với message mẫu docs/kafka/samples: message đẩy lên
 * /topic/meetings/{id}/state, /transcript và thông báo MEETING_STARTED.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:meetingstate;MODE=MySQL;DB_CLOSE_DELAY=-1", "spring.datasource.username=sa",
        "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=none", "spring.flyway.enabled=false",
        "meetmate.kafka.listener-auto-startup=false", "meetmate.mail.dispatch-delay-ms=3600000",
        "meetmate.reminders.scan-delay-ms=3600000", "meetmate.cleanup.cron=-"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MeetingStateConsumerTest {
    static final String MEETING = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";
    static final UUID MEETING_ID = UUID.fromString(MEETING);
    static final String STATE = "/topic/meetings/" + MEETING + "/state";
    static final String TRANSCRIPT = "/topic/meetings/" + MEETING + "/transcript";
    static final String LAN = "11111111-1111-4111-8111-111111111111";
    static final String MINH = "22222222-2222-4222-8222-222222222222";
    static final String HA = "33333333-3333-4333-8333-333333333333";

    @Autowired MeetingEventsListener meetings;
    @Autowired TranscriptEventsListener transcripts;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    @MockitoSpyBean SimpMessagingTemplate messaging;
    @MockitoBean UserProfiles profiles;
    @MockitoBean JavaMailSender mail;

    @BeforeAll
    void schema() throws IOException {
        NotificationTestSupport.createSchema(db);
    }

    @BeforeEach
    void clean() {
        NotificationTestSupport.clear(db);
        clearInvocations(messaging);
        for (String[] user : new String[][]{{LAN, "lan@example.com"}, {MINH, "minh@example.com"},
                {HA, "ha@example.com"}}) {
            db.update("INSERT INTO user_directory (user_id, email, display_name, synced_at) VALUES (?, ?, 'Người', ?)",
                    user[0], user[1], Timestamp.from(Instant.now()));
        }
    }

    @Test
    void startedPushesLiveAndNotifiesOnlyInviteesNotInRoom() throws Exception {
        String started = event("meeting.started", node -> { });
        consume("meeting.started", started);

        MeetingStateMessage state = singleState();
        assertThat(state.kind()).isEqualTo("STATUS_CHANGED");
        assertThat(state.status()).isEqualTo("LIVE");
        assertThat(state.autoEndAt()).isEqualTo(Instant.parse("2026-12-15T06:58:00Z"));
        assertThat(state.offsetMs()).isZero();
        assertThat(state.occurredAt()).isEqualTo(Instant.parse("2026-12-15T02:58:00Z"));
        assertThat(json.readTree(json.writeValueAsString(state)).has("userId")).isFalse();

        // Lan chủ trì, Minh đang JOINED: chỉ Hà (INVITED) nhận thông báo; email loại này mặc định tắt.
        List<Map<String, Object>> rows = db.queryForList(
                "SELECT user_id, title, body, link FROM notifications WHERE type = 'MEETING_STARTED'");
        assertThat(rows).singleElement().satisfies(row -> {
            assertThat(row.get("USER_ID")).isEqualTo(HA);
            assertThat(row.get("TITLE")).isEqualTo("Cuộc họp đã bắt đầu: Họp sprint 3");
            assertThat(row.get("BODY")).isEqualTo("Lan đã bắt đầu cuộc họp \"Họp sprint 3\". Vào phòng để tham gia.");
            assertThat(row.get("LINK")).isEqualTo("meetmate://meetings/" + MEETING);
        });
        assertThat(db.queryForObject("SELECT COUNT(*) FROM email_deliveries", Integer.class)).isZero();

        clearInvocations(messaging);
        consume("meeting.started", started);
        verify(messaging, never()).convertAndSend(eq(STATE), any(Object.class));
        assertThat(db.queryForObject("SELECT COUNT(*) FROM notifications WHERE type = 'MEETING_STARTED'",
                Integer.class)).isEqualTo(1);
    }

    @Test
    void startedCountsLeftAsNotInRoomAndSendsEmailWhenEnabled() throws Exception {
        db.update("INSERT INTO notification_preferences (user_id, type, email_enabled, os_notification_enabled, updated_at) VALUES (?, 'MEETING_STARTED', TRUE, TRUE, ?)",
                MINH, Timestamp.from(Instant.now()));
        consume("meeting.started", event("meeting.started", node ->
                ((ObjectNode) node.withArray("participants").get(1)).put("status", "LEFT")));

        assertThat(db.queryForList("SELECT user_id FROM notifications WHERE type = 'MEETING_STARTED' ORDER BY user_id",
                String.class)).containsExactly(MINH, HA);
        assertThat(db.queryForList("SELECT template_key FROM email_deliveries WHERE to_email = 'minh@example.com'",
                String.class)).containsExactly("meeting-started");
        assertThat(db.queryForObject("SELECT COUNT(*) FROM email_deliveries", Integer.class)).isEqualTo(1);
    }

    @Test
    void pauseResumeEndAndParticipantsPushState() throws Exception {
        consume("meeting.paused", event("meeting.paused", node -> { }));
        consume("meeting.resumed", event("meeting.resumed", node -> { }));
        consume("meeting.ended", event("meeting.ended", node -> { }));
        consume("participant.joined", event("participant.joined", node -> { }));
        consume("participant.left", event("participant.left", node -> { }));
        consume("participant.media-changed", event("participant.media-changed", node -> { }));

        List<MeetingStateMessage> states = states(6);
        assertThat(states).extracting(MeetingStateMessage::kind, MeetingStateMessage::status,
                        MeetingStateMessage::offsetMs)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("STATUS_CHANGED", "PAUSED", 1320000L),
                        org.assertj.core.groups.Tuple.tuple("STATUS_CHANGED", "LIVE", 1500000L),
                        org.assertj.core.groups.Tuple.tuple("STATUS_CHANGED", "ENDED", null),
                        org.assertj.core.groups.Tuple.tuple("PARTICIPANT_JOINED", "SCHEDULED", null),
                        org.assertj.core.groups.Tuple.tuple("PARTICIPANT_LEFT", "LIVE", null),
                        org.assertj.core.groups.Tuple.tuple("PARTICIPANT_MEDIA_CHANGED", "LIVE", null));
        assertThat(states.get(3).userId()).isEqualTo(UUID.fromString(MINH));
        assertThat(states.get(4).userId()).isEqualTo(UUID.fromString(HA));
        assertThat(states.get(5).userId()).isEqualTo(UUID.fromString(MINH));
        assertThat(states).allSatisfy(state -> assertThat(state.meetingId()).isEqualTo(MEETING_ID));
        assertThat(db.queryForObject("SELECT COUNT(*) FROM notifications", Integer.class)).isZero();
    }

    @Test
    void duplicateStateMessageIsPushedOnce() throws Exception {
        String joined = event("participant.joined", node -> { });
        consume("participant.joined", joined);
        consume("participant.joined", joined);
        states(1);
    }

    @Test
    void cancelledAndTermsChangePushState() throws Exception {
        consume("meeting.cancelled", event("meeting.cancelled", node -> { }));
        consume("meeting.updated", event("meeting.updated", node -> { }));
        consume("meeting.updated", event("meeting.updated", node -> node.put("termsChanged", false)));

        List<MeetingStateMessage> states = states(2);
        assertThat(states.get(0).kind()).isEqualTo("STATUS_CHANGED");
        assertThat(states.get(0).status()).isEqualTo("CANCELLED");
        assertThat(states.get(1).kind()).isEqualTo("POLICY_UPDATED");
        assertThat(states.get(1).termsVersion()).isEqualTo(2);
    }

    @Test
    void transcriptSegmentIsPushedAsIsWithoutStoring() throws Exception {
        String segment = NotificationTestSupport.sample("transcript.segment-finalized");
        transcripts.onMessage(new ConsumerRecord<>("transcript.segment-finalized", 0, 0, MEETING, segment));

        ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
        verify(messaging).convertAndSend(eq(TRANSCRIPT), payload.capture());
        TranscriptSegmentMessage message = (TranscriptSegmentMessage) payload.getValue();
        assertThat(json.readTree(json.writeValueAsString(message))).isEqualTo(json.readTree("""
                {"meetingId": "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
                 "segmentId": "eeeeeeee-eeee-4eee-8eee-eeeeeeeeeee1",
                 "startMs": 1800000, "endMs": 1806500,
                 "speakerKey": "user:11111111-1111-4111-8111-111111111111", "speakerName": "Lan",
                 "text": "Mình chốt demo với thầy vào thứ Sáu tuần này nhé.", "confidence": 0.93}
                """));
        assertThat(message.toString()).doesNotContain("Mình chốt").doesNotContain("Lan");
        assertThat(db.queryForObject("SELECT COUNT(*) FROM processed_events", Integer.class)).isZero();

        // Gửi lặp: không claim nên đẩy lại, desktop bỏ đoạn trùng theo segmentId.
        transcripts.onMessage(new ConsumerRecord<>("transcript.segment-finalized", 0, 1, MEETING, segment));
        verify(messaging, times(2)).convertAndSend(eq(TRANSCRIPT), any(Object.class));
    }

    @Test
    void invalidPayloadGoesToDlqWithoutText() throws Exception {
        ObjectNode segment = (ObjectNode) json.readTree(NotificationTestSupport.sample("transcript.segment-finalized"));
        segment.put("confidence", 1.5);
        assertThatThrownBy(() -> transcripts.onMessage(new ConsumerRecord<>("transcript.segment-finalized", 0, 0,
                MEETING, json.writeValueAsString(segment))))
                .isInstanceOf(InvalidEventException.class).message().doesNotContain("Mình chốt");
        assertThatThrownBy(() -> transcripts.onMessage(new ConsumerRecord<>("transcript.segment-finalized", 0, 0,
                MEETING, "{\"text\": \"Mình chốt demo")))
                .isInstanceOf(InvalidEventException.class).message().doesNotContain("Mình chốt");
        assertThatThrownBy(() -> consume("participant.left", event("participant.left", node -> node.remove("reason"))))
                .isInstanceOf(InvalidEventException.class);
        assertThatThrownBy(() -> consume("meeting.paused", event("meeting.paused", node -> node.put("offsetMs", -1))))
                .isInstanceOf(InvalidEventException.class);
        verify(messaging, never()).convertAndSend(anyString(), any(Object.class));
    }

    private void consume(String topic, String body) {
        meetings.onMessage(new ConsumerRecord<>(topic, 0, 0, MEETING, body));
    }

    private String event(String topic, Consumer<ObjectNode> change) throws IOException {
        ObjectNode node = (ObjectNode) json.readTree(NotificationTestSupport.sample(topic));
        node.put("messageId", UUID.randomUUID().toString());
        change.accept(node);
        return json.writeValueAsString(node);
    }

    private MeetingStateMessage singleState() {
        return states(1).get(0);
    }

    private List<MeetingStateMessage> states(int expected) {
        ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
        verify(messaging, times(expected)).convertAndSend(eq(STATE), payload.capture());
        return payload.getAllValues().stream().map(MeetingStateMessage.class::cast).toList();
    }
}
