package vn.meetmate.notification.config;

import vn.meetmate.notification.messaging.InvalidEventException;
import vn.meetmate.notification.messaging.KafkaTopics;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;

import java.nio.charset.StandardCharsets;

/**
 * Xử lý lỗi consumer (docs/kafka/events.md, mục "Consumer"): lỗi tạm thời retry 1, 2, 4 giây rồi vào
 * notification.dlq; InvalidEventException vào DLQ ngay. Message DLQ giữ key và payload gốc, thêm header
 * x-original-topic và x-error-code. Gửi DLQ thất bại thì không commit offset.
 */
@Configuration
public class KafkaConfig {

    @Bean
    DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<Object, Object> template) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(template,
                (record, exception) -> new TopicPartition(KafkaTopics.DLQ, record.partition()));
        recoverer.setFailIfSendResultIsError(true);
        // Không ghi message và stacktrace của exception vào header: có thể chứa nội dung cuộc họp (P13).
        recoverer.setExceptionHeadersCreator((headers, exception, isKey, names) -> {
        });
        recoverer.setHeadersFunction((record, exception) -> new RecordHeaders(new RecordHeader[]{
                new RecordHeader("x-original-topic", record.topic().getBytes(StandardCharsets.UTF_8)),
                new RecordHeader("x-error-code", errorCode(exception).getBytes(StandardCharsets.UTF_8))}));
        ExponentialBackOffWithMaxRetries backOff = new ExponentialBackOffWithMaxRetries(3);
        backOff.setInitialInterval(1000);
        backOff.setMultiplier(2);
        backOff.setMaxInterval(4000);
        DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, backOff);
        handler.addNotRetryableExceptions(InvalidEventException.class);
        return handler;
    }

    private static String errorCode(Exception exception) {
        Throwable cause = NestedExceptionUtils.getMostSpecificCause(exception);
        return cause instanceof InvalidEventException ? "INVALID_EVENT" : cause.getClass().getSimpleName();
    }
}
