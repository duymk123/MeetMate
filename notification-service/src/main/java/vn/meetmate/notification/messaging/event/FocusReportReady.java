package vn.meetmate.notification.messaging.event;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** focus.report-ready (docs/kafka/events.md), key meetingId. Người không có cảnh báo không có trong danh sách. */
public record FocusReportReady(@NotNull UUID messageId,
                               @NotBlank String eventType,
                               @NotNull Instant occurredAt,
                               @NotNull UUID meetingId,
                               @NotNull UUID teamId,
                               @NotNull UUID hostId,
                               @NotBlank String meetingTitle,
                               @NotNull Instant disputeDeadline,
                               @NotNull Instant reviewDeadline,
                               @NotNull List<@NotNull @Valid Participant> participantsWithWarnings)
        implements BusinessEvent {
    public record Participant(@NotNull UUID userId, @NotNull @Positive Integer warningCount) {}

    @Override
    public UUID key() {
        return meetingId;
    }
}
