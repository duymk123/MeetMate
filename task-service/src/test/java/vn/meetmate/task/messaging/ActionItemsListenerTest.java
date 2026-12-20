package vn.meetmate.task.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.validation.Validation;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import vn.meetmate.task.common.Priority;
import vn.meetmate.task.messaging.event.ActionItemsExtracted;
import vn.meetmate.task.service.SuggestionImportService;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/** DUY-19: message mẫu actionitems.extracted đi tới service; payload sai vào DLQ ngay. */
class ActionItemsListenerTest {
    private static final String MEETING = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";

    private final ObjectMapper json = new ObjectMapper().findAndRegisterModules();
    private final SuggestionImportService imports = mock(SuggestionImportService.class);
    private final ActionItemsListener listener = new ActionItemsListener(
            new EventDecoder(json, Validation.buildDefaultValidatorFactory().getValidator()), imports);

    @Test
    void sampleReachesService() throws Exception {
        listener.onMessage(record(node -> { }));

        ArgumentCaptor<ActionItemsExtracted> event = ArgumentCaptor.forClass(ActionItemsExtracted.class);
        verify(imports).importSuggestions(event.capture());
        assertThat(event.getValue().generation()).isEqualTo(1);
        assertThat(event.getValue().replaceSuggested()).isFalse();
        assertThat(event.getValue().items()).singleElement().satisfies(item -> {
            assertThat(item.itemKey()).isEqualTo("item-1");
            assertThat(item.priority()).isEqualTo(Priority.HIGH);
            assertThat(item.confidence()).isEqualByComparingTo(new BigDecimal("0.86"));
            assertThat(item.segmentIds()).containsExactly(UUID.fromString("eeeeeeee-eeee-4eee-8eee-eeeeeeeeeee2"));
        });
        assertThat(event.getValue().toString()).doesNotContain("màn hình biên bản");
    }

    @Test
    void invalidPayloadGoesToDlq() throws Exception {
        ConsumerRecord<String, String> noSegments = record(node ->
                ((ObjectNode) node.withArray("items").get(0)).putArray("segmentIds"));
        ConsumerRecord<String, String> badConfidence = record(node ->
                ((ObjectNode) node.withArray("items").get(0)).put("confidence", 1.5));
        ConsumerRecord<String, String> wrongKey = new ConsumerRecord<>("actionitems.extracted", 0, 0,
                UUID.randomUUID().toString(), record(node -> { }).value());

        assertThatThrownBy(() -> listener.onMessage(noSegments)).isInstanceOf(InvalidEventException.class);
        assertThatThrownBy(() -> listener.onMessage(badConfidence)).isInstanceOf(InvalidEventException.class);
        assertThatThrownBy(() -> listener.onMessage(wrongKey)).isInstanceOf(InvalidEventException.class);
        verifyNoInteractions(imports);
    }

    private ConsumerRecord<String, String> record(Consumer<ObjectNode> change) throws Exception {
        ObjectNode node = (ObjectNode) json.readTree(
                Files.readString(Path.of("..", "docs", "kafka", "samples", "actionitems.extracted.json")));
        change.accept(node);
        return new ConsumerRecord<>("actionitems.extracted", 0, 0, MEETING, node.toString());
    }
}
