package vn.meetmate.meeting.messaging;

import vn.meetmate.meeting.entity.OutboxEvent;
import vn.meetmate.meeting.repository.OutboxEventRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Ghi message Kafka vào outbox_events trong cùng transaction với thay đổi nghiệp vụ (docs/kafka/events.md,
 * mục "Producer"). Envelope phẳng: messageId, eventType, occurredAt, rồi các trường nghiệp vụ.
 */
@Component
public class OutboxWriter {
    private final OutboxEventRepository repository;
    private final ObjectMapper mapper;

    public OutboxWriter(OutboxEventRepository repository, ObjectMapper mapper) {
        this.repository = repository;
        this.mapper = mapper;
    }

    /**
     * @param eventType  tên topic, lấy từ {@link KafkaTopics}
     * @param key        Kafka key; trường khóa tương ứng (meetingId, teamId...) phải có trong fields với cùng giá trị
     * @param occurredAt thời điểm nghiệp vụ, không phải lúc gửi
     * @param fields     trường nghiệp vụ theo payload của topic; trường tùy chọn gửi null, không bỏ
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID append(String eventType, UUID key, Instant occurredAt, Map<String, Object> fields) {
        if (!fields.containsValue(key)) {
            throw new IllegalArgumentException("Payload of " + eventType + " must contain its Kafka key");
        }
        UUID messageId = UUID.randomUUID();
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("messageId", messageId);
        envelope.put("eventType", eventType);
        envelope.put("occurredAt", occurredAt);
        envelope.putAll(fields);

        OutboxEvent event = new OutboxEvent();
        event.setId(messageId);
        event.setAggregateId(key);
        event.setEventType(eventType);
        event.setCreatedAt(occurredAt);
        try {
            event.setPayload(mapper.writeValueAsString(envelope));
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Cannot serialize outbox payload " + eventType, error);
        }
        repository.save(event);
        return messageId;
    }
}
