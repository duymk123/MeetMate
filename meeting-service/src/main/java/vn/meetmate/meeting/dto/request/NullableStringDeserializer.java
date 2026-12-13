package vn.meetmate.meeting.dto.request;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;

import java.io.IOException;
import java.util.Optional;

/**
 * Trường nullable của request PATCH: không gửi thành null (giữ nguyên), gửi null thành Optional.empty() (xóa giá
 * trị), có giá trị thành Optional.of. Jackson mặc định cho cả hai trường hợp đầu là Optional.empty() khi
 * tham số của record vắng mặt.
 */
public class NullableStringDeserializer extends JsonDeserializer<Optional<String>> {

    @Override
    public Optional<String> deserialize(JsonParser parser, DeserializationContext context) throws IOException {
        return Optional.ofNullable(context.readValue(parser, String.class));
    }

    @Override
    public Optional<String> getNullValue(DeserializationContext context) {
        return Optional.empty();
    }

    @Override
    public Object getAbsentValue(DeserializationContext context) {
        return null;
    }
}
