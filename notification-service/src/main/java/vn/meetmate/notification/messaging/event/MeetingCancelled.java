package vn.meetmate.notification.messaging.event;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** meeting.cancelled (docs/kafka/events.md), key meetingId. reason tùy chọn, tối đa 500 ký tự. */
public record MeetingCancelled(@NotNull UUID messageId,
                               @NotBlank String eventType,
                               @NotNull Instant occurredAt,
                               @NotNull UUID meetingId,
                               @NotNull @Positive Long meetingVersion,
                               @NotNull UUID teamId,
                               @NotBlank String teamName,
                               @NotBlank String title,
                               @NotNull UUID hostId,
                               @NotBlank String timezone,
                               @NotNull Instant scheduledStartAt,
                               @NotEmpty List<@NotNull UUID> inviteeIds,
                               String reason,
                               @NotNull UUID cancelledBy) implements BusinessEvent {
    @Override
    public UUID key() {
        return meetingId;
    }
}
