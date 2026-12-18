package vn.meetmate.notification.messaging.event;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

/** team.member-invited (docs/kafka/events.md): mỗi lời mời email một message, gửi lại thì resend = true. */
public record TeamMemberInvited(@NotNull UUID messageId,
                                @NotBlank String eventType,
                                @NotNull Instant occurredAt,
                                @NotNull UUID teamId,
                                @NotBlank String teamName,
                                @NotNull UUID invitationId,
                                @NotBlank @Size(max = 254) String email,
                                @NotNull UUID invitedBy,
                                @NotBlank String invitedByName,
                                @NotNull Instant expiresAt,
                                @NotNull Boolean resend) implements BusinessEvent {
    @Override
    public UUID key() {
        return teamId;
    }
}
