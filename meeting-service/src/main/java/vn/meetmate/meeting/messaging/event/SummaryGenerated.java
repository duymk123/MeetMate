package vn.meetmate.meeting.messaging.event;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import vn.meetmate.meeting.common.LlmMode;
import vn.meetmate.meeting.dto.MinutesContent;

import java.time.Instant;
import java.util.UUID;

/**
 * summary.generated (docs/kafka/events.md), key meetingId. content là biên bản: không log (P13), nên toString không in
 * content.
 */
public record SummaryGenerated(@NotNull UUID messageId,
                               @NotBlank String eventType,
                               @NotNull Instant occurredAt,
                               @NotNull UUID meetingId,
                               @NotNull UUID jobId,
                               @NotNull UUID hostId,
                               @NotNull @Positive Integer generation,
                               @NotNull LlmMode llmMode,
                               @NotBlank @Size(max = 30) String promptVersion,
                               @NotNull @Valid MinutesContent content,
                               @NotNull @PositiveOrZero Integer droppedItemCount) implements BusinessEvent {
    @Override
    public UUID key() {
        return meetingId;
    }

    @Override
    public String toString() {
        return "SummaryGenerated[messageId=" + messageId + ", meetingId=" + meetingId + ", generation=" + generation
                + "]";
    }
}
