package vn.meetmate.focus.messaging.event;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.UUID;

/** participant.left (docs/kafka/events.md): rời phòng, mất kết nối quá 2 phút hoặc bị bỏ khỏi cuộc họp. */
public record ParticipantLeft(@NotNull UUID messageId,
                              @NotBlank String eventType,
                              @NotNull Instant occurredAt,
                              @NotNull UUID meetingId,
                              @NotNull UUID userId) implements BusinessEvent {
    @Override
    public UUID key() {
        return meetingId;
    }
}
