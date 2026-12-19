package vn.meetmate.focus.messaging.event;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** meeting.ended (docs/kafka/events.md): cuộc họp kết thúc, hoặc tạo cuộc họp nhập file ghi âm (IMPORT). */
public record MeetingEnded(@NotNull UUID messageId,
                           @NotBlank String eventType,
                           @NotNull Instant occurredAt,
                           @NotNull UUID meetingId,
                           @NotNull UUID teamId,
                           @NotBlank String title,
                           @NotNull UUID hostId,
                           @NotNull Instant startedAt,
                           @NotNull Instant endedAt,
                           @NotNull List<@NotNull @Valid Pause> pauses,
                           @NotNull @Valid FocusPolicySnapshot focusPolicy) implements BusinessEvent {

    /** Mili giây từ startedAt. resumedAtMs null khi cuộc họp kết thúc lúc đang tạm dừng. */
    public record Pause(@NotNull Long pausedAtMs, Long resumedAtMs) {
    }

    @Override
    public UUID key() {
        return meetingId;
    }
}
