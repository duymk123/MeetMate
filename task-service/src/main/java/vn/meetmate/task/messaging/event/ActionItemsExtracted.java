package vn.meetmate.task.messaging.event;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import vn.meetmate.task.common.Priority;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * actionitems.extracted (docs/kafka/events.md), key meetingId. Giới hạn độ dài lấy theo cột của tasks và task_sources.
 * quote là nội dung phiên âm: không log (P13), nên toString không in items.
 */
public record ActionItemsExtracted(@NotNull UUID messageId,
                                   @NotBlank String eventType,
                                   @NotNull Instant occurredAt,
                                   @NotNull UUID meetingId,
                                   @NotNull UUID teamId,
                                   @NotNull UUID hostId,
                                   @NotBlank @Size(max = 200) String meetingTitle,
                                   @NotNull Instant meetingStartedAt,
                                   @NotNull UUID jobId,
                                   @NotNull @Positive Integer generation,
                                   @NotNull Boolean replaceSuggested,
                                   @NotBlank @Size(max = 30) String promptVersion,
                                   @NotNull @Size(max = 30) List<@NotNull @Valid Item> items) implements BusinessEvent {
    @Override
    public UUID key() {
        return meetingId;
    }

    @Override
    public String toString() {
        return "ActionItemsExtracted[messageId=" + messageId + ", meetingId=" + meetingId + ", generation="
                + generation + ", items=" + (items == null ? 0 : items.size()) + "]";
    }

    public record Item(@NotBlank @Size(max = 50) String itemKey,
                       @NotNull @Size(min = 3, max = 200) String title,
                       @Size(max = 2000) String description,
                       UUID suggestedAssigneeId,
                       String suggestedAssigneeName,
                       Instant dueAt,
                       @Size(max = 200) String originalDueText,
                       @NotNull Priority priority,
                       @NotEmpty List<@NotNull UUID> segmentIds,
                       @NotBlank @Size(max = 2000) String quote,
                       @NotBlank String speakerName,
                       @NotNull @PositiveOrZero Long startMs,
                       @NotNull @DecimalMin("0") @DecimalMax("1") BigDecimal confidence) {
        @Override
        public String toString() {
            return "Item[itemKey=" + itemKey + "]";
        }
    }
}
