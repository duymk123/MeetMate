package vn.meetmate.notification.messaging.event;

import java.time.Instant;
import java.util.UUID;

/**
 * Trường chung của envelope Kafka (docs/kafka/events.md, mục "Envelope"). Mỗi topic một record implements
 * interface này; key() trả trường khóa (meetingId, teamId...) để so với Kafka key.
 */
public interface BusinessEvent {
    /** Giữ nguyên qua retry và replay; dùng để dedup. */
    UUID messageId();

    /** Bằng tên topic. */
    String eventType();

    /** Thời điểm nghiệp vụ xảy ra, UTC. */
    Instant occurredAt();

    /** Trường làm Kafka key. */
    UUID key();
}
