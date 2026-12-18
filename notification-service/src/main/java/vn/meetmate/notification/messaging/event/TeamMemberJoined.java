package vn.meetmate.notification.messaging.event;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.UUID;

/** team.member-joined (docs/kafka/events.md). invitationId chỉ có khi joinedVia = INVITATION. */
public record TeamMemberJoined(@NotNull UUID messageId,
                               @NotBlank String eventType,
                               @NotNull Instant occurredAt,
                               @NotNull UUID teamId,
                               @NotBlank String teamName,
                               @NotNull UUID userId,
                               @NotBlank String displayName,
                               @NotNull JoinedVia joinedVia,
                               UUID invitationId,
                               @NotNull UUID ownerId) implements BusinessEvent {
    public enum JoinedVia { INVITATION, INVITE_CODE, CREATOR }

    @Override
    public UUID key() {
        return teamId;
    }
}
