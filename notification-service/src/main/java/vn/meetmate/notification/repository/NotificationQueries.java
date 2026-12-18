package vn.meetmate.notification.repository;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import vn.meetmate.notification.common.NotificationType;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** notifications và notification_preferences. Ghi trong transaction của consumer, cùng claim processed_events. */
@Repository
public class NotificationQueries {
    /** V16: thông báo trong app giữ 90 ngày (BR-NOTI-02). */
    public static final Duration RETENTION = Duration.ofDays(90);

    public record NewNotification(UUID userId, NotificationType type, String title, String body, String link,
                                  UUID teamId, UUID sourceMessageId) {}

    private final NamedParameterJdbcTemplate jdbc;

    public NotificationQueries(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** @return id của thông báo mới */
    public UUID insert(NewNotification notification, Instant at) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO notifications (id, user_id, type, title, body, link, team_id, source_message_id,
                                           created_at, expires_at)
                VALUES (:id, :userId, :type, :title, :body, :link, :teamId, :sourceMessageId, :createdAt, :expiresAt)
                """, new MapSqlParameterSource().addValue("id", id.toString())
                .addValue("userId", notification.userId().toString()).addValue("type", notification.type().name())
                .addValue("title", notification.title()).addValue("body", notification.body())
                .addValue("link", notification.link())
                .addValue("teamId", notification.teamId() == null ? null : notification.teamId().toString())
                .addValue("sourceMessageId", notification.sourceMessageId().toString())
                .addValue("createdAt", Timestamp.from(at)).addValue("expiresAt", Timestamp.from(at.plus(RETENTION))));
        return id;
    }

    /** @return lựa chọn email của người dùng cho loại này, rỗng nếu chưa đổi khác mặc định */
    public Optional<Boolean> emailPreference(UUID userId, NotificationType type) {
        return jdbc.queryForList("""
                SELECT email_enabled FROM notification_preferences WHERE user_id = :userId AND type = :type
                """, Map.of("userId", userId.toString(), "type", type.name()), Boolean.class).stream().findFirst();
    }
}
