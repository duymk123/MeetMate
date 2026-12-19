package vn.meetmate.focus.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.validation.Validation;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import vn.meetmate.focus.common.FocusLevel;
import vn.meetmate.focus.messaging.event.MeetingEnded;
import vn.meetmate.focus.messaging.event.MeetingStarted;
import vn.meetmate.focus.messaging.event.ParticipantLeft;
import vn.meetmate.focus.service.MeetingEventService;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/** Message mẫu của docs/kafka/samples qua EventDecoder thật; sai hợp đồng thì đi thẳng focus.dlq. */
class MeetingEventsListenerTest {
    private static final String MEETING = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";
    private static final String STARTED = KafkaTopics.MEETING_STARTED;
    private static final String LEFT = KafkaTopics.PARTICIPANT_LEFT;
    private static final String ENDED = KafkaTopics.MEETING_ENDED;

    private final ObjectMapper json = new ObjectMapper().findAndRegisterModules();
    private final MeetingEventService meetings = mock(MeetingEventService.class);
    private final MeetingEventsListener listener = new MeetingEventsListener(
            new EventDecoder(json, Validation.buildDefaultValidatorFactory().getValidator()), meetings);

    @Test
    void samplesReachTheService() throws Exception {
        for (String topic : new String[]{STARTED, LEFT, ENDED}) {
            listener.onMessage(record(topic, MEETING, sample(topic).toString()));
        }

        ArgumentCaptor<MeetingStarted> started = ArgumentCaptor.forClass(MeetingStarted.class);
        verify(meetings).meetingStarted(started.capture());
        assertThat(started.getValue().title()).isEqualTo("Họp sprint 3");
        assertThat(started.getValue().focusPolicy().level()).isEqualTo(FocusLevel.MEDIUM);
        assertThat(started.getValue().focusPolicy().appExceptions()).containsExactly("figma");

        ArgumentCaptor<ParticipantLeft> left = ArgumentCaptor.forClass(ParticipantLeft.class);
        verify(meetings).participantLeft(left.capture());
        assertThat(left.getValue().userId()).isEqualTo(UUID.fromString("33333333-3333-4333-8333-333333333333"));
        assertThat(left.getValue().occurredAt()).isEqualTo(Instant.parse("2026-12-15T03:40:00Z"));

        ArgumentCaptor<MeetingEnded> ended = ArgumentCaptor.forClass(MeetingEnded.class);
        verify(meetings).meetingEnded(ended.capture());
        assertThat(ended.getValue().endedAt()).isEqualTo(Instant.parse("2026-12-15T04:00:00Z"));
        assertThat(ended.getValue().pauses())
                .containsExactly(new MeetingEnded.Pause(1_320_000L, 1_500_000L));
    }

    @Test
    void contractViolationsGoToDlqWithoutTouchingData() throws Exception {
        expectInvalid(STARTED, body -> body.remove("focusPolicy"));
        expectInvalid(STARTED, body -> ((ObjectNode) body.get("focusPolicy")).put("level", "EXTREME"));
        expectInvalid(STARTED, body -> ((ObjectNode) body.get("focusPolicy")).remove("cameraEnabled"));
        expectInvalid(STARTED, body -> ((ObjectNode) body.get("focusPolicy")).remove("enabled"));
        expectInvalid(STARTED, body -> body.put("eventType", "meeting.updated"));
        expectInvalid(LEFT, body -> body.remove("userId"));
        expectInvalid(LEFT, body -> body.put("occurredAt", "hôm nay"));
        expectInvalid(ENDED, body -> body.remove("endedAt"));
        expectInvalid(ENDED, body -> body.remove("pauses"));
        expectInvalid(ENDED, body -> ((ObjectNode) body.get("pauses").get(0)).remove("pausedAtMs"));
        assertThatThrownBy(() -> listener.onMessage(record(STARTED, MEETING, "{")))
                .isInstanceOf(InvalidEventException.class);
        // Kafka key khác meetingId của payload.
        assertThatThrownBy(() -> listener.onMessage(
                record(LEFT, UUID.randomUUID().toString(), sample(LEFT).toString())))
                .isInstanceOf(InvalidEventException.class);
        verifyNoInteractions(meetings);
    }

    private void expectInvalid(String topic, Consumer<ObjectNode> change) throws Exception {
        ObjectNode body = sample(topic);
        change.accept(body);
        assertThatThrownBy(() -> listener.onMessage(record(topic, MEETING, body.toString())))
                .as(body.toString()).isInstanceOf(InvalidEventException.class);
    }

    private ObjectNode sample(String topic) throws Exception {
        return (ObjectNode) json.readTree(Files.readString(Path.of("..", "docs", "kafka", "samples", topic + ".json")));
    }

    private static ConsumerRecord<String, String> record(String topic, String key, String body) {
        return new ConsumerRecord<>(topic, 0, 0, key, body);
    }
}
