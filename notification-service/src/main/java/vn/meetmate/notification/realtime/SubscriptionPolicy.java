package vn.meetmate.notification.realtime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import vn.meetmate.notification.client.MeetingParticipants;
import vn.meetmate.notification.client.MeetingParticipants.Participant;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Quyền SUBSCRIBE theo notification-service-openapi.yaml: /user/queue/notifications cho mọi người đã CONNECT;
 * /topic/meetings/{id}/state và /transcript cho người được mời chưa bị REMOVED; /topic/meetings/{id}/focus chỉ chủ
 * trì. Kết quả của meeting-service cache 30 giây; meeting-service không trả lời thì từ chối và không cache.
 */
@Component
public class SubscriptionPolicy {
    public static final String NOTIFICATIONS = "/user/queue/notifications";
    static final Duration CACHE_TTL = Duration.ofSeconds(30);
    private static final int CACHE_PRUNE_SIZE = 10_000;
    private static final Pattern MEETING_TOPIC = Pattern.compile(
            "/topic/meetings/([0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12})/(state|transcript|focus)");
    private static final Logger log = LoggerFactory.getLogger(SubscriptionPolicy.class);

    private record Key(UUID meetingId, UUID userId) {}

    private record Cached(Optional<Participant> participant, Instant expiresAt) {}

    private final MeetingParticipants participants;
    private final Clock clock;
    private final Map<Key, Cached> cache = new ConcurrentHashMap<>();

    public SubscriptionPolicy(MeetingParticipants participants, Clock clock) {
        this.participants = participants;
        this.clock = clock;
    }

    public boolean allows(UUID userId, String destination) {
        if (destination == null) return false;
        if (NOTIFICATIONS.equals(destination)) return true;
        Matcher topic = MEETING_TOPIC.matcher(destination);
        if (!topic.matches()) return false;
        Optional<Participant> participant;
        try {
            participant = participant(UUID.fromString(topic.group(1)), userId);
        } catch (RuntimeException unavailable) {
            log.warn("Chưa kiểm được quyền SUBSCRIBE: {}", unavailable.getClass().getSimpleName());
            return false;
        }
        if (participant.isEmpty() || participant.get().removed()) return false;
        return !"focus".equals(topic.group(2)) || participant.get().host();
    }

    /** Bỏ kết quả đã cache để lần SUBSCRIBE sau hỏi lại meeting-service (người vừa bị bỏ hoặc được mời lại). */
    public void evict(UUID meetingId, UUID userId) {
        cache.remove(new Key(meetingId, userId));
    }

    /** meetingId của destination /topic/meetings/{id}/(state|transcript|focus); destination khác thì rỗng. */
    public static Optional<UUID> meetingOf(String destination) {
        if (destination == null) return Optional.empty();
        Matcher topic = MEETING_TOPIC.matcher(destination);
        return topic.matches() ? Optional.of(UUID.fromString(topic.group(1))) : Optional.empty();
    }

    private Optional<Participant> participant(UUID meetingId, UUID userId) {
        Instant now = clock.instant();
        Key key = new Key(meetingId, userId);
        Cached cached = cache.get(key);
        if (cached != null && cached.expiresAt().isAfter(now)) return cached.participant();
        Optional<Participant> fresh = participants.find(meetingId, userId);
        if (cache.size() > CACHE_PRUNE_SIZE) {
            cache.values().removeIf(entry -> !entry.expiresAt().isAfter(now));
        }
        cache.put(key, new Cached(fresh, now.plus(CACHE_TTL)));
        return fresh;
    }
}
