package vn.meetmate.notification.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.messaging.converter.ByteArrayMessageConverter;
import org.springframework.messaging.converter.CompositeMessageConverter;
import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;
import vn.meetmate.notification.client.MeetingParticipants;
import vn.meetmate.notification.client.MeetingParticipants.Participant;
import vn.meetmate.notification.client.UserProfiles;
import vn.meetmate.notification.common.NotificationType;
import vn.meetmate.notification.messaging.MeetingEventsListener;
import vn.meetmate.notification.messaging.TranscriptEventsListener;
import vn.meetmate.notification.repository.NotificationQueries.NewNotification;
import vn.meetmate.notification.realtime.SubscriptionPolicy;

import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * UC-NOTI-01 hub /ws/realtime chạy thật trên cổng ngẫu nhiên: JWT ở CONNECT, quyền SUBSCRIBE, frame ERROR, đẩy sau
 * commit. JwtDecoder và meeting-service được mock.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:realtimehub;MODE=MySQL;DB_CLOSE_DELAY=-1", "spring.datasource.username=sa",
        "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=none", "spring.flyway.enabled=false",
        "meetmate.kafka.listener-auto-startup=false", "meetmate.mail.dispatch-delay-ms=3600000",
        "meetmate.reminders.scan-delay-ms=3600000", "meetmate.cleanup.cron=-"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RealtimeHubTest {
    static final UUID LAN = UUID.fromString("11111111-1111-4111-8111-111111111111");
    static final UUID MEETING = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    /** Cache quyền SUBSCRIBE giữ 30 giây trong cùng context: mỗi test dùng một cuộc họp riêng. */
    private UUID meeting;
    static final String ORIGIN = "http://localhost:5173";

    @LocalServerPort int port;
    @Autowired JdbcTemplate db;
    @Autowired NotificationWriter writer;
    @Autowired PlatformTransactionManager transactions;
    @Autowired ObjectMapper json;
    @Autowired MeetingEventsListener meetingEvents;
    @Autowired TranscriptEventsListener transcriptEvents;
    @MockitoBean JwtDecoder decoder;
    @MockitoBean MeetingParticipants participants;
    @MockitoBean UserProfiles profiles;
    @MockitoBean JavaMailSender mail;

    private WebSocketStompClient client;
    private final BlockingQueue<String> errors = new LinkedBlockingQueue<>();

    @BeforeAll
    void schema() throws Exception {
        NotificationTestSupport.createSchema(db);
    }

    @BeforeEach
    void setUp() {
        errors.clear();
        meeting = UUID.randomUUID();
        client = new WebSocketStompClient(new StandardWebSocketClient());
        // Frame ERROR không có content-type thành byte[]; frame thông báo application/json thành JsonNode.
        client.setMessageConverter(new CompositeMessageConverter(List.of(new ByteArrayMessageConverter(),
                new MappingJackson2MessageConverter())));
        when(decoder.decode("good")).thenReturn(jwt(LAN, Instant.now().plusSeconds(300)));
        when(decoder.decode("bad")).thenThrow(new BadJwtException("invalid"));
    }

    @AfterEach
    void tearDown() {
        client.stop();
    }

    @Test
    void connectWithoutOrWithBadTokenGetsUnauthorized() throws Exception {
        connect(null);
        assertThat(errors.poll(5, TimeUnit.SECONDS)).isEqualTo("UNAUTHORIZED");
        connect("bad");
        assertThat(errors.poll(5, TimeUnit.SECONDS)).isEqualTo("UNAUTHORIZED");
    }

    @Test
    void notificationIsPushedAfterCommitOnly() throws Exception {
        StompSession session = connect("good").get(5, TimeUnit.SECONDS);
        BlockingQueue<JsonNode> frames = subscribe(session, SubscriptionPolicy.NOTIFICATIONS);
        Thread.sleep(500);

        TransactionTemplate tx = new TransactionTemplate(transactions);
        tx.executeWithoutResult(status -> {
            writer.create(notification("Đã hủy"), Instant.now());
            status.setRollbackOnly();
        });
        tx.executeWithoutResult(status -> writer.create(notification("Lời mời họp: Họp sprint 3"), Instant.now()));

        JsonNode frame = frames.poll(5, TimeUnit.SECONDS);
        assertThat(frame).isNotNull();
        assertThat(frame.get("title").asText()).isEqualTo("Lời mời họp: Họp sprint 3");
        assertThat(frame.get("type").asText()).isEqualTo("MEETING_SCHEDULED");
        assertThat(frame.get("meetingId").asText()).isEqualTo(MEETING.toString());
        assertThat(frame.get("read").asBoolean()).isFalse();
        assertThat(frame.get("createdAt").asText()).endsWith("Z");
        assertThat(frames.poll(300, TimeUnit.MILLISECONDS)).isNull();
        assertThat(errors).isEmpty();
    }

    @Test
    void invitedParticipantMaySubscribeStateButNotFocus() throws Exception {
        when(participants.find(meeting, LAN)).thenReturn(Optional.of(new Participant(meeting, LAN, "PARTICIPANT", "JOINED")));
        StompSession session = connect("good").get(5, TimeUnit.SECONDS);
        subscribe(session, "/topic/meetings/" + meeting + "/state");
        subscribe(session, "/topic/meetings/" + meeting + "/transcript");
        assertThat(errors.poll(500, TimeUnit.MILLISECONDS)).isNull();

        subscribe(session, "/topic/meetings/" + meeting + "/focus");
        assertThat(errors.poll(5, TimeUnit.SECONDS)).isEqualTo("FORBIDDEN");
    }

    @Test
    void hostMaySubscribeFocus() throws Exception {
        when(participants.find(meeting, LAN)).thenReturn(Optional.of(new Participant(meeting, LAN, "HOST", "JOINED")));
        StompSession session = connect("good").get(5, TimeUnit.SECONDS);
        subscribe(session, "/topic/meetings/" + meeting + "/focus");
        assertThat(errors.poll(500, TimeUnit.MILLISECONDS)).isNull();
    }

    @Test
    void removedOrUnknownParticipantOrOtherDestinationIsForbidden() throws Exception {
        when(participants.find(any(), any())).thenReturn(Optional.empty());
        when(participants.find(meeting, LAN)).thenReturn(Optional.of(new Participant(meeting, LAN, "PARTICIPANT", "REMOVED")));
        for (String destination : List.of("/topic/meetings/" + meeting + "/state",
                "/topic/meetings/" + UUID.randomUUID() + "/state", "/topic/other", "/queue/notifications-user1",
                "/user/queue/other")) {
            subscribe(connectSettled(), destination);
            assertThat(errors.poll(5, TimeUnit.SECONDS)).as(destination).isEqualTo("FORBIDDEN");
        }
    }

    @Test
    void expiredTokenStopsMessagesWithUnauthorized() throws Exception {
        when(decoder.decode("short")).thenReturn(jwt(LAN, Instant.now().plusSeconds(2)));
        StompSession session = connect("short").get(5, TimeUnit.SECONDS);
        BlockingQueue<JsonNode> frames = subscribe(session, SubscriptionPolicy.NOTIFICATIONS);
        Thread.sleep(2_500);

        new TransactionTemplate(transactions).executeWithoutResult(status ->
                writer.create(notification("Sau khi hết hạn"), Instant.now()));

        assertThat(errors.poll(5, TimeUnit.SECONDS)).isEqualTo("UNAUTHORIZED");
        assertThat(frames).isEmpty();
    }

    /** MINH-18, MINH-19 qua hub thật: đoạn phiên âm tới mọi người xem; người bị bỏ mất topic cuộc họp (BR-TRANS-03). */
    @Test
    void removedParticipantLosesMeetingTopicsWhileHostKeepsThem() throws Exception {
        UUID host = UUID.fromString("22222222-2222-4222-8222-222222222222");
        when(decoder.decode("host")).thenReturn(jwt(host, Instant.now().plusSeconds(300)));
        when(participants.find(meeting, LAN)).thenReturn(Optional.of(new Participant(meeting, LAN, "PARTICIPANT", "JOINED")));
        when(participants.find(meeting, host)).thenReturn(Optional.of(new Participant(meeting, host, "HOST", "JOINED")));
        BlockingQueue<String> hostErrors = new LinkedBlockingQueue<>();
        StompSession lanSession = connect("good").get(5, TimeUnit.SECONDS);
        StompSession hostSession = connect("host", hostErrors).get(5, TimeUnit.SECONDS);
        BlockingQueue<JsonNode> lanState = subscribe(lanSession, "/topic/meetings/" + meeting + "/state");
        BlockingQueue<JsonNode> lanTranscript = subscribe(lanSession, "/topic/meetings/" + meeting + "/transcript");
        BlockingQueue<JsonNode> hostState = subscribe(hostSession, "/topic/meetings/" + meeting + "/state");
        BlockingQueue<JsonNode> hostTranscript = subscribe(hostSession, "/topic/meetings/" + meeting + "/transcript");
        Thread.sleep(500);

        transcriptEvents.onMessage(record("transcript.segment-finalized", node -> { }));
        for (BlockingQueue<JsonNode> frames : List.of(lanTranscript, hostTranscript)) {
            JsonNode segment = frames.poll(5, TimeUnit.SECONDS);
            assertThat(segment).isNotNull();
            assertThat(segment.get("meetingId").asText()).isEqualTo(meeting.toString());
            assertThat(segment.get("text").asText()).isEqualTo("Mình chốt demo với thầy vào thứ Sáu tuần này nhé.");
            assertThat(segment.get("speakerName").asText()).isEqualTo("Lan");
        }

        meetingEvents.onMessage(record("participant.left", node -> {
            node.put("userId", LAN.toString());
            node.put("reason", "REMOVED");
        }));
        JsonNode left = hostState.poll(5, TimeUnit.SECONDS);
        assertThat(left).isNotNull();
        assertThat(left.get("kind").asText()).isEqualTo("PARTICIPANT_LEFT");
        assertThat(left.get("userId").asText()).isEqualTo(LAN.toString());
        assertThat(errors.poll(5, TimeUnit.SECONDS)).isEqualTo("FORBIDDEN");
        assertThat(lanState).isEmpty();
        assertThat(hostErrors).isEmpty();

        // Nối lại: meeting-service giờ trả REMOVED, cache cũ đã bị xóa nên SUBSCRIBE bị từ chối ngay.
        when(participants.find(meeting, LAN)).thenReturn(Optional.of(new Participant(meeting, LAN, "PARTICIPANT", "REMOVED")));
        subscribe(connectSettled(), "/topic/meetings/" + meeting + "/transcript");
        assertThat(errors.poll(5, TimeUnit.SECONDS)).isEqualTo("FORBIDDEN");

        transcriptEvents.onMessage(record("transcript.segment-finalized", node -> { }));
        assertThat(hostTranscript.poll(5, TimeUnit.SECONDS)).isNotNull();
        assertThat(lanTranscript).isEmpty();
    }

    private ConsumerRecord<String, String> record(String topic, java.util.function.Consumer<ObjectNode> change)
            throws Exception {
        ObjectNode node = (ObjectNode) json.readTree(NotificationTestSupport.sample(topic));
        node.put("messageId", UUID.randomUUID().toString());
        node.put("meetingId", meeting.toString());
        change.accept(node);
        return new ConsumerRecord<>(topic, 0, 0, meeting.toString(), json.writeValueAsString(node));
    }

    @Test
    void clientCannotSend() throws Exception {
        StompSession session = connectSettled();
        session.send("/app/anything", "xin chào".getBytes(StandardCharsets.UTF_8));
        assertThat(errors.poll(5, TimeUnit.SECONDS)).isEqualTo("FORBIDDEN");
    }

    @Test
    void unknownOriginIsRejectedAtHandshake() {
        WebSocketHttpHeaders headers = new WebSocketHttpHeaders();
        headers.setOrigin("http://evil.example");
        CompletableFuture<StompSession> session = client.connectAsync("ws://localhost:" + port + "/ws/realtime",
                headers, bearer("good"), new Handler());
        assertThatThrownBy(() -> session.get(5, TimeUnit.SECONDS)).isInstanceOf(ExecutionException.class);
    }

    /** Bản desktop đóng gói mở WebSocket từ file:// gửi "Origin: file://". */
    @Test
    void packagedDesktopOriginIsAccepted() throws Exception {
        WebSocketHttpHeaders headers = new WebSocketHttpHeaders();
        headers.setOrigin("file://");
        StompHeaders connect = new StompHeaders();
        connect.add("Authorization", "Bearer good");
        StompSession session = client.connectAsync("ws://localhost:" + port + "/ws/realtime", headers, connect,
                new StompSessionHandlerAdapter() {}).get(5, TimeUnit.SECONDS);
        assertThat(session.isConnected()).isTrue();
    }

    /**
     * Client nhận CONNECTED có thể trước khi luồng gửi của server nhả khóa. Bị từ chối đúng lúc đó thì Spring
     * (ConcurrentWebSocketSessionDecorator) đóng phiên và bỏ frame ERROR đang chờ, nên chờ một nhịp rồi mới gửi.
     */
    private StompSession connectSettled() throws Exception {
        StompSession session = connect("good").get(5, TimeUnit.SECONDS);
        Thread.sleep(200);
        return session;
    }

    private CompletableFuture<StompSession> connect(String token) {
        return connect(token, errors);
    }

    private CompletableFuture<StompSession> connect(String token, BlockingQueue<String> errorQueue) {
        WebSocketHttpHeaders headers = new WebSocketHttpHeaders();
        headers.setOrigin(ORIGIN);
        return client.connectAsync("ws://localhost:" + port + "/ws/realtime", headers, bearer(token),
                new Handler(errorQueue));
    }

    private static StompHeaders bearer(String token) {
        StompHeaders headers = new StompHeaders();
        if (token != null) headers.add("Authorization", "Bearer " + token);
        return headers;
    }

    private static BlockingQueue<JsonNode> subscribe(StompSession session, String destination) {
        BlockingQueue<JsonNode> frames = new LinkedBlockingQueue<>();
        session.subscribe(destination, new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) {
                return JsonNode.class;
            }

            @Override
            public void handleFrame(StompHeaders headers, Object payload) {
                frames.add((JsonNode) payload);
            }
        });
        return frames;
    }

    private static NewNotification notification(String title) {
        return new NewNotification(LAN, NotificationType.MEETING_SCHEDULED, title, "Nội dung",
                "meetmate://meetings/" + MEETING, null, MEETING, UUID.randomUUID());
    }

    private static Jwt jwt(UUID subject, Instant expiresAt) {
        return Jwt.withTokenValue("good").header("alg", "RS256").subject(subject.toString())
                .claim("azp", "meetmate-desktop").claim("realm_access", Map.of("roles", List.of("USER")))
                .issuedAt(expiresAt.minusSeconds(600)).expiresAt(expiresAt).build();
    }

    /** Frame ERROR tới handler của phiên; header message là mã lỗi. */
    private class Handler extends StompSessionHandlerAdapter {
        private final BlockingQueue<String> target;

        Handler() {
            this(errors);
        }

        Handler(BlockingQueue<String> target) {
            this.target = target;
        }

        @Override
        public Type getPayloadType(StompHeaders headers) {
            return byte[].class;
        }

        @Override
        public void handleFrame(StompHeaders headers, Object payload) {
            target.add(String.valueOf(headers.getFirst("message")));
        }
    }
}
