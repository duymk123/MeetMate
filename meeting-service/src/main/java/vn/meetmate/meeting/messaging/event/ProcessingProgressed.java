package vn.meetmate.meeting.messaging.event;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import vn.meetmate.meeting.common.ProcessingStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * processing.progressed (docs/kafka/events.md), key meetingId. status chỉ là PENDING đến COMPLETED; FAILED đi qua
 * processing.failed. reprocessCount không dùng: số lần tạo lại do API tạo lại đếm (UC-SUM-04).
 */
public record ProcessingProgressed(@NotNull UUID messageId,
                                   @NotBlank String eventType,
                                   @NotNull Instant occurredAt,
                                   @NotNull UUID meetingId,
                                   @NotNull UUID jobId,
                                   @NotNull ProcessingStatus status,
                                   @NotNull @Positive Integer sequence,
                                   @NotNull @PositiveOrZero Integer reprocessCount) implements BusinessEvent {
    @Override
    public UUID key() {
        return meetingId;
    }
}
