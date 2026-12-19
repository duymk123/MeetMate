package vn.meetmate.notification.realtime;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Phiên STOMP đang mở: người dùng, hạn token (chặn MESSAGE sau khi token hết hạn, COMMON-ARCHITECTURE mục 16) và cuộc
 * họp mà người đó vừa mất quyền xem (BR-TRANS-03). Chỉ đúng khi chạy một instance, như simple broker.
 */
@Component
public class RealtimeSessions {
    private record Session(UUID userId, Instant expiresAt, Set<UUID> revokedMeetings) {}

    private final Map<String, Session> sessions = new ConcurrentHashMap<>();

    public void register(String sessionId, RealtimeUser user) {
        if (sessionId != null) {
            sessions.put(sessionId, new Session(user.userId(), user.expiresAt(), ConcurrentHashMap.newKeySet()));
        }
    }

    /** Phiên không có trong danh sách (chưa CONNECT xong) coi như chưa hết hạn. */
    public boolean expired(String sessionId, Instant now) {
        Session session = sessionId == null ? null : sessions.get(sessionId);
        return session != null && !now.isBefore(session.expiresAt());
    }

    /** Mọi phiên đang mở của người này mất quyền nhận message của cuộc họp. */
    public void revoke(UUID userId, UUID meetingId) {
        sessions.values().stream().filter(session -> session.userId().equals(userId))
                .forEach(session -> session.revokedMeetings().add(meetingId));
    }

    /** Người này được mời lại: bỏ đánh dấu thu hồi trên các phiên đang mở. */
    public void restore(UUID userId, UUID meetingId) {
        sessions.values().stream().filter(session -> session.userId().equals(userId))
                .forEach(session -> session.revokedMeetings().remove(meetingId));
    }

    public boolean revoked(String sessionId, UUID meetingId) {
        Session session = sessionId == null ? null : sessions.get(sessionId);
        return session != null && session.revokedMeetings().contains(meetingId);
    }

    @EventListener
    public void onDisconnect(SessionDisconnectEvent event) {
        sessions.remove(event.getSessionId());
    }
}
