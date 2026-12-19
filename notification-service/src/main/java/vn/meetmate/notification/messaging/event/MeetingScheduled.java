package vn.meetmate.notification.messaging.event;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * meeting.scheduled (docs/kafka/events.md), key meetingId. inviteeIds gồm cả chủ trì. startImmediately true là họp
 * ngay, không có lời nhắc. Chỉ khai báo trường notification-service dùng; trường khác bị bỏ qua.
 */
public record MeetingScheduled(@NotNull UUID messageId,
                               @NotBlank String eventType,
                               @NotNull Instant occurredAt,
                               @NotNull UUID meetingId,
                               @NotNull @Positive Long meetingVersion,
                               @NotNull UUID teamId,
                               @NotBlank String teamName,
                               @NotBlank String title,
                               @NotNull UUID hostId,
                               @NotBlank String hostName,
                               @NotNull Instant scheduledStartAt,
                               @NotNull @Positive Integer expectedDurationMinutes,
                               @NotBlank String timezone,
                               @NotEmpty List<@NotNull UUID> inviteeIds,
                               String externalMeetingUrl,
                               @NotNull Boolean startImmediately) implements BusinessEvent {
    @Override
    public UUID key() {
        return meetingId;
    }
}
