package vn.meetmate.notification.realtime;

import java.security.Principal;
import java.time.Instant;
import java.util.UUID;

/**
 * Người dùng của một phiên STOMP, dựng từ JWT ở frame CONNECT. getName() là userId để
 * convertAndSendToUser(userId, "/queue/notifications") tới đúng mọi phiên của người đó. expiresAt là exp của token.
 */
public record RealtimeUser(UUID userId, Instant expiresAt) implements Principal {
    @Override
    public String getName() {
        return userId.toString();
    }

    public boolean expiredAt(Instant now) {
        return !now.isBefore(expiresAt);
    }
}
