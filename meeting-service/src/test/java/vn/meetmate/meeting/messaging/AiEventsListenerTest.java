package vn.meetmate.meeting.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.validation.Validation;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import vn.meetmate.meeting.common.LlmMode;
import vn.meetmate.meeting.common.ProcessingFailureReason;
import vn.meetmate.meeting.common.ProcessingStatus;
import vn.meetmate.meeting.messaging.event.ProcessingFailed;
import vn.meetmate.meeting.messaging.event.ProcessingProgressed;
import vn.meetmate.meeting.messaging.event.SummaryGenerated;
import vn.meetmate.meeting.service.AiResultService;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/** DUY-14: message mẫu docs/kafka/samples của ai-service qua EventDecoder thật; sai hợp đồng thì đi DLQ. */
class AiEventsListenerTest {
    private static final String MEETING = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";

    private final ObjectMapper json = new ObjectMapper().findAndRegisterModules();
    private final AiResultService results = mock(AiResultService.class);
    private final AiEventsListener listener = new AiEventsListener(
            new EventDecoder(json, Validation.buildDefaultValidatorFactory().getValidator()), results);

    @Test
    void samplesReachService() throws Exception {
        listener.onMessage(record("processing.progressed", node -> { }));
        listener.onMessage(record("summary.generated", node -> { }));
        listener.onMessage(record("processing.failed", node -> { }));

        ArgumentCaptor<ProcessingProgressed> progressed = ArgumentCaptor.forClass(ProcessingProgressed.class);
        verify(results).progressed(progressed.capture());
        assertThat(progressed.getValue().status()).isEqualTo(ProcessingStatus.SUMMARIZING);
        assertThat(progressed.getValue().sequence()).isEqualTo(2);

        ArgumentCaptor<SummaryGenerated> summary = ArgumentCaptor.forClass(SummaryGenerated.class);
        verify(results).summaryGenerated(summary.capture());
        assertThat(summary.getValue().generation()).isEqualTo(1);
        assertThat(summary.getValue().llmMode()).isEqualTo(LlmMode.EXTERNAL_API);
        assertThat(summary.getValue().content().topics()).singleElement()
                .satisfies(topic -> assertThat(topic.points()).hasSize(1));
        assertThat(summary.getValue().content().decisions().get(0).evidence())
                .containsExactly(UUID.fromString("eeeeeeee-eeee-4eee-8eee-eeeeeeeeeee1"));
        assertThat(summary.getValue().toString()).doesNotContain("Demo");

        ArgumentCaptor<ProcessingFailed> failed = ArgumentCaptor.forClass(ProcessingFailed.class);
        verify(results).failed(failed.capture());
        assertThat(failed.getValue().reason()).isEqualTo(ProcessingFailureReason.LLM_UNAVAILABLE);
        assertThat(failed.getValue().sequence()).isEqualTo(3);
    }

    @Test
    void contractViolationsGoToDlqWithoutTouchingData() throws Exception {
        for (ConsumerRecord<String, String> bad : new ConsumerRecord[]{
                record("processing.progressed", node -> node.put("status", "DONE")),
                record("processing.progressed", node -> node.put("sequence", 0)),
                record("processing.failed", node -> node.put("reason", "DISK_FULL")),
                record("summary.generated", node -> node.put("generation", 0)),
                record("summary.generated", node -> node.remove("content")),
                record("summary.generated", node -> ((ObjectNode) node.get("content")).put("overview", "x".repeat(1001))),
                record("summary.generated", node -> ((ObjectNode) node.get("content").get("topics").get(0)).remove("title")),
                record("summary.generated", node -> ((ObjectNode) node.get("content").get("decisions").get(0))
                        .putArray("evidence").add("eeeeeeee")),
                record("summary.generated", node -> node.put("meetingId", UUID.randomUUID().toString()))}) {
            assertThatThrownBy(() -> listener.onMessage(bad)).as(bad.value())
                    .isInstanceOf(InvalidEventException.class);
        }
        assertThatThrownBy(() -> listener.onMessage(new ConsumerRecord<>("minutes.published", 0, 0, MEETING, "{}")))
                .isInstanceOf(InvalidEventException.class);
        verifyNoInteractions(results);
    }

    private ConsumerRecord<String, String> record(String topic, Consumer<ObjectNode> change) throws Exception {
        ObjectNode node = (ObjectNode) json.readTree(
                Files.readString(Path.of("..", "docs", "kafka", "samples", topic + ".json")));
        change.accept(node);
        return new ConsumerRecord<>(topic, 0, 0, MEETING, node.toString());
    }
}
