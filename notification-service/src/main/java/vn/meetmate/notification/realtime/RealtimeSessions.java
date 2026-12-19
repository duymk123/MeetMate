package vn.meetmate.notification.realtime;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Hạn token của từng phiên STOMP, để chặn frame MESSAGE gửi ra sau khi token hết hạn (COMMON-ARCHITECTURE mục 16). */
@Component
public class RealtimeSessions {
    private final Map<String, Instant> expiries = new ConcurrentHashMap<>();

    public void register(String sessionId, RealtimeUser user) {
        if (sessionId != null) expiries.put(sessionId, user.expiresAt());
    }

    /** Phiên không có trong danh sách (chưa CONNECT xong) coi như chưa hết hạn. */
    public boolean expired(String sessionId, Instant now) {
        Instant expiresAt = sessionId == null ? null : expiries.get(sessionId);
        return expiresAt != null && !now.isBefore(expiresAt);
    }

    @EventListener
    public void onDisconnect(SessionDisconnectEvent event) {
        expiries.remove(event.getSessionId());
    }
}
