package vn.meetmate.notification.messaging;

import vn.meetmate.notification.messaging.event.BusinessEvent;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.module.SimpleModule;
import jakarta.validation.Validator;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.UUID;

/**
 * Cổng kiểm hợp đồng của mọi consumer: JSON thành record đúng loại, Bean Validation, eventType khớp topic,
 * trường khóa khớp Kafka key. Trường lạ bị bỏ qua để producer thêm trường mới không làm vỡ consumer cũ.
 */
@Component
public class EventDecoder {
    private static final String UUID_PATTERN = "[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}";

    private final ObjectMapper mapper;
    private final Validator validator;

    public EventDecoder(ObjectMapper mapper, Validator validator) {
        this.mapper = mapper.copy()
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        this.mapper.registerModule(new SimpleModule().addDeserializer(UUID.class, new StrictUuidDeserializer()));
        this.validator = validator;
    }

    public <T extends BusinessEvent> T decode(String body, Class<T> type, String topic, String key) {
        T event;
        try {
            event = mapper.readValue(body, type);
        } catch (JsonProcessingException | IllegalArgumentException error) {
            throw new InvalidEventException("Invalid event JSON");
        }
        if (event == null || !validator.validate(event).isEmpty()
                || !topic.equals(event.eventType())
                || event.key() == null || !event.key().toString().equals(key)) {
            throw new InvalidEventException("Invalid event contract");
        }
        return event;
    }

    /** UUID phải là chuỗi 36 ký tự (docs/kafka/events.md, mục "Các quy tắc khác"). */
    private static final class StrictUuidDeserializer extends JsonDeserializer<UUID> {
        @Override
        public UUID deserialize(JsonParser parser, DeserializationContext context) throws IOException {
            if (!parser.hasToken(JsonToken.VALUE_STRING) || !parser.getText().matches(UUID_PATTERN)) {
                throw JsonMappingException.from(parser, "Invalid UUID field");
            }
            return UUID.fromString(parser.getText());
        }
    }
}
