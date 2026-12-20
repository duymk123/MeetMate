package vn.meetmate.notification.messaging.event;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** minutes.published (docs/kafka/events.md), key meetingId. decisions chỉ có văn bản, không có bằng chứng. */
public record MinutesPublished(@NotNull UUID messageId,
                               @NotBlank String eventType,
                               @NotNull Instant occurredAt,
                               @NotNull UUID meetingId,
                               @NotNull UUID teamId,
                               @NotBlank String teamName,
                               @NotBlank String title,
                               @NotBlank String timezone,
                               @NotNull Instant startedAt,
                               @NotNull @Positive Integer versionNumber,
                               @NotNull Boolean republished,
                               @NotNull UUID publishedBy,
                               @NotNull String overview,
                               @NotNull List<@NotNull String> decisions,
                               @NotNull Boolean aiGenerated) implements BusinessEvent {
    @Override
    public UUID key() {
        return meetingId;
    }
}
