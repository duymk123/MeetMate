package vn.meetmate.notification.messaging.event;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.UUID;

/** team.member-removed (docs/kafka/events.md): trưởng nhóm xóa (UC-TEAM-04) hoặc thành viên tự rời (UC-TEAM-05). */
public record TeamMemberRemoved(@NotNull UUID messageId,
                                @NotBlank String eventType,
                                @NotNull Instant occurredAt,
                                @NotNull UUID teamId,
                                @NotBlank String teamName,
                                @NotNull UUID userId,
                                @NotNull Reason reason,
                                @NotNull UUID removedBy,
                                @NotNull UUID ownerId) implements BusinessEvent {
    public enum Reason { REMOVED_BY_OWNER, LEFT }

    @Override
    public UUID key() {
        return teamId;
    }
}
