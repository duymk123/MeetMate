package vn.meetmate.notification.messaging.event;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.time.Instant;
import java.util.UUID;

/**
 * transcript.segment-finalized (docs/kafka/events.md), key meetingId. text là nội dung phiên âm: không log (P13,
 * BR-TRANS-05), nên toString không in text và speakerName.
 */
public record TranscriptSegmentFinalized(@NotNull UUID messageId,
                                         @NotBlank String eventType,
                                         @NotNull Instant occurredAt,
                                         @NotNull UUID meetingId,
                                         @NotNull UUID segmentId,
                                         @NotNull @PositiveOrZero Long startMs,
                                         @NotNull @PositiveOrZero Long endMs,
                                         @NotBlank String speakerKey,
                                         @NotBlank String speakerName,
                                         @NotNull String text,
                                         @NotNull @DecimalMin("0") @DecimalMax("1") Double confidence)
        implements BusinessEvent {
    @Override
    public UUID key() {
        return meetingId;
    }

    @Override
    public String toString() {
        return "TranscriptSegmentFinalized[messageId=" + messageId + ", meetingId=" + meetingId + ", segmentId="
                + segmentId + "]";
    }
}
