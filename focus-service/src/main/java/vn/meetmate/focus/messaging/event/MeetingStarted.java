package vn.meetmate.focus.messaging.event;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.UUID;

/** meeting.started (docs/kafka/events.md): cuộc họp SCHEDULED sang LIVE. Chỉ khai báo trường focus-service dùng. */
public record MeetingStarted(@NotNull UUID messageId,
                             @NotBlank String eventType,
                             @NotNull Instant occurredAt,
                             @NotNull UUID meetingId,
                             @NotNull UUID teamId,
                             @NotBlank String title,
                             @NotNull UUID hostId,
                             @NotNull Instant startedAt,
                             @NotNull @Valid FocusPolicySnapshot focusPolicy) implements BusinessEvent {
    @Override
    public UUID key() {
        return meetingId;
    }
}
