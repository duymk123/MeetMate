package vn.meetmate.notification.messaging.event;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.time.Instant;
import java.util.UUID;

/**
 * summary.generated (docs/kafka/events.md), key meetingId. Chỉ đọc các trường cần cho thông báo; content (biên bản)
 * không được đọc để không lọt vào thông báo hay log (BR-NOTI-03, P13).
 */
public record SummaryGenerated(@NotNull UUID messageId,
                               @NotBlank String eventType,
                               @NotNull Instant occurredAt,
                               @NotNull UUID meetingId,
                               @NotNull UUID jobId,
                               @NotNull UUID hostId,
                               @NotNull @Positive Integer generation) implements BusinessEvent {
    @Override
    public UUID key() {
        return meetingId;
    }
}
