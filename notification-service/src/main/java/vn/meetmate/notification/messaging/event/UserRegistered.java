package vn.meetmate.notification.messaging.event;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

/** user.registered (docs/kafka/events.md), key userId. */
public record UserRegistered(@NotNull UUID messageId,
                             @NotBlank String eventType,
                             @NotNull Instant occurredAt,
                             @NotNull UUID userId,
                             @NotBlank @Size(max = 254) String email,
                             @NotBlank String fullName,
                             @NotBlank String displayName,
                             @NotNull Instant registeredAt) implements BusinessEvent {
    @Override
    public UUID key() {
        return userId;
    }
}
