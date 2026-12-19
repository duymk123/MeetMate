package vn.meetmate.notification.messaging.event;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * meeting.updated (docs/kafka/events.md), key meetingId. previousScheduledStartAt chỉ có khi đổi giờ. updatedBy null
 * khi hệ thống bỏ người rời nhóm khỏi cuộc họp (UC-TEAM-04).
 */
public record MeetingUpdated(@NotNull UUID messageId,
                             @NotBlank String eventType,
                             @NotNull Instant occurredAt,
                             @NotNull UUID meetingId,
                             @NotNull @Positive Long meetingVersion,
                             @NotNull UUID teamId,
                             @NotBlank String teamName,
                             @NotBlank String title,
                             @NotNull UUID hostId,
                             @NotBlank String timezone,
                             @NotEmpty List<@NotBlank String> changedFields,
                             @NotNull Instant scheduledStartAt,
                             Instant previousScheduledStartAt,
                             @NotEmpty List<@NotNull UUID> inviteeIds,
                             @NotNull List<@NotNull UUID> addedInviteeIds,
                             @NotNull List<@NotNull UUID> removedInviteeIds,
                             @NotNull @Positive Integer termsVersion,
                             @NotNull Boolean termsChanged,
                             UUID updatedBy) implements BusinessEvent {
    public static final String SCHEDULED_START_AT = "scheduledStartAt";

    @Override
    public UUID key() {
        return meetingId;
    }
}
