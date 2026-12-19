package vn.meetmate.meeting.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.validation.Validation;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import vn.meetmate.meeting.messaging.event.TeamMemberRemoved;
import vn.meetmate.meeting.service.TeamMembershipService;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/** NEN-MEET-01: message mẫu của docs/kafka/samples qua EventDecoder thật; sai hợp đồng thì đi DLQ. */
class TeamEventsListenerTest {
    private static final Path SAMPLE = Path.of("..", "docs", "kafka", "samples", "team.member-removed.json");
    private static final String TEAM = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";

    private final ObjectMapper json = new ObjectMapper().findAndRegisterModules();
    private final TeamMembershipService membership = mock(TeamMembershipService.class);
    private final TeamEventsListener listener = new TeamEventsListener(
            new EventDecoder(json, Validation.buildDefaultValidatorFactory().getValidator()), membership);

    @Test
    void sampleMessageReachesService() throws Exception {
        listener.onMemberRemoved(record(TEAM, Files.readString(SAMPLE)));

        ArgumentCaptor<TeamMemberRemoved> event = ArgumentCaptor.forClass(TeamMemberRemoved.class);
        verify(membership).memberRemoved(event.capture());
        assertThat(event.getValue().messageId()).isEqualTo(UUID.fromString("00000000-0000-4000-8000-000000000203"));
        assertThat(event.getValue().userId()).isEqualTo(UUID.fromString("33333333-3333-4333-8333-333333333333"));
        assertThat(event.getValue().reason()).isEqualTo(TeamMemberRemoved.Reason.REMOVED_BY_OWNER);
        assertThat(event.getValue().occurredAt()).isEqualTo(Instant.parse("2026-12-14T08:00:00Z"));
    }

    @Test
    void unknownFieldsAreIgnored() throws Exception {
        ObjectNode body = sample();
        body.put("newField", "producer mới thêm");

        listener.onMemberRemoved(record(TEAM, body.toString()));

        verify(membership).memberRemoved(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void contractViolationsGoToDlqWithoutTouchingData() throws Exception {
        ObjectNode missingUser = sample();
        missingUser.remove("userId");
        ObjectNode badReason = sample();
        badReason.put("reason", "KICKED");
        ObjectNode wrongType = sample();
        wrongType.put("eventType", "team.member-joined");

        for (String body : new String[]{missingUser.toString(), badReason.toString(), wrongType.toString(), "{"}) {
            assertThatThrownBy(() -> listener.onMemberRemoved(record(TEAM, body)))
                    .isInstanceOf(InvalidEventException.class);
        }
        // Kafka key khác teamId của payload.
        assertThatThrownBy(() -> listener.onMemberRemoved(record(UUID.randomUUID().toString(), sample().toString())))
                .isInstanceOf(InvalidEventException.class);
        verifyNoInteractions(membership);
    }

    private ObjectNode sample() throws Exception {
        return (ObjectNode) json.readTree(Files.readString(SAMPLE));
    }

    private static ConsumerRecord<String, String> record(String key, String body) {
        return new ConsumerRecord<>(KafkaTopics.TEAM_MEMBER_REMOVED, 0, 0, key, body);
    }
}
