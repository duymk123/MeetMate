package vn.meetmate.notification.messaging;

/** Message sai hợp đồng: không retry, KafkaConfig đưa thẳng vào DLQ. Message lỗi không chứa payload. */
public class InvalidEventException extends RuntimeException {
    public InvalidEventException(String message) {
        super(message);
    }
}
