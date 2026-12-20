package vn.meetmate.notification.messaging.event;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.time.Instant;
import java.util.UUID;

/** focus.live-status (docs/kafka/events.md), key meetingId. Không có userId người bị cảnh báo (BR-FOCUS-03). */
public record FocusLiveStatus(@NotNull UUID messageId,
                              @NotBlank String eventType,
                              @NotNull Instant occurredAt,
                              @NotNull UUID meetingId,
                              @NotNull UUID hostId,
                              @NotNull @PositiveOrZero Integer distractedCount,
                              @NotNull @PositiveOrZero Integer monitoredCount,
                              @NotNull @PositiveOrZero Long sequence) implements BusinessEvent {
    @Override
    public UUID key() {
        return meetingId;
    }
}
