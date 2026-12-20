package vn.meetmate.notification.repository;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import vn.meetmate.notification.common.NotificationType;
import vn.meetmate.notification.dto.response.NotificationView;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** notifications và notification_preferences. Ghi trong transaction của consumer, cùng claim processed_events. */
@Repository
public class NotificationQueries {
    /** V16: thông báo trong app giữ 90 ngày (BR-NOTI-02). */
    public static final Duration RETENTION = Duration.ofDays(90);

    /** meetingId, taskId null khi thông báo không gắn với cuộc họp, công việc. */
    public record NewNotification(UUID userId, NotificationType type, String title, String body, String link,
                                  UUID teamId, UUID meetingId, UUID taskId, UUID sourceMessageId) {
        public NewNotification(UUID userId, NotificationType type, String title, String body, String link,
                               UUID teamId, UUID meetingId, UUID sourceMessageId) {
            this(userId, type, title, body, link, teamId, meetingId, null, sourceMessageId);
        }

        public NewNotification(UUID userId, NotificationType type, String title, String body, String link,
                               UUID teamId, UUID sourceMessageId) {
            this(userId, type, title, body, link, teamId, null, null, sourceMessageId);
        }
    }

    private static final String COLUMNS = """
            id, type, title, body, link, team_id, meeting_id, task_id, read_at, created_at
            """;
    private static final RowMapper<NotificationView> VIEW = (row, index) -> new NotificationView(
            UUID.fromString(row.getString("id")), NotificationType.valueOf(row.getString("type")),
            row.getString("title"), row.getString("body"), row.getString("link"), uuid(row, "team_id"),
            uuid(row, "meeting_id"), uuid(row, "task_id"), row.getTimestamp("read_at") != null,
            row.getTimestamp("created_at").toInstant());

    private final NamedParameterJdbcTemplate jdbc;

    public NotificationQueries(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** @return id của thông báo mới */
    public UUID insert(NewNotification notification, Instant at) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO notifications (id, user_id, type, title, body, link, team_id, meeting_id, task_id,
                                           source_message_id, created_at, expires_at)
                VALUES (:id, :userId, :type, :title, :body, :link, :teamId, :meetingId, :taskId, :sourceMessageId, :createdAt,
                        :expiresAt)
                """, params(id, notification, at));
        return id;
    }

    /**
     * Như insert nhưng bỏ qua khi đã có thông báo cùng source_message_id, user_id, type (uk_notifications_source).
     * @return id của thông báo mới, rỗng nếu đã có
     */
    public Optional<UUID> insertIfAbsent(NewNotification notification, Instant at) {
        UUID id = UUID.randomUUID();
        int rows = jdbc.update("""
                INSERT IGNORE INTO notifications (id, user_id, type, title, body, link, team_id, meeting_id,
                                                  task_id, source_message_id, created_at, expires_at)
                VALUES (:id, :userId, :type, :title, :body, :link, :teamId, :meetingId, :taskId, :sourceMessageId, :createdAt,
                        :expiresAt)
                """, params(id, notification, at));
        return rows == 1 ? Optional.of(id) : Optional.empty();
    }

    /** @return lựa chọn email của người dùng cho loại này, rỗng nếu chưa đổi khác mặc định */
    public Optional<Boolean> emailPreference(UUID userId, NotificationType type) {
        return jdbc.queryForList("""
                SELECT email_enabled FROM notification_preferences WHERE user_id = :userId AND type = :type
                """, Map.of("userId", userId.toString(), "type", type.name()), Boolean.class).stream().findFirst();
    }

    /** Thông báo còn hạn của một người, mới nhất trước. after: chỉ lấy thông báo tạo sau thời điểm này. */
    public List<NotificationView> page(UUID userId, boolean unreadOnly, Instant after, Instant now, int offset,
                                       int limit) {
        return jdbc.query("SELECT " + COLUMNS + " FROM notifications WHERE " + filter(unreadOnly, after)
                        + " ORDER BY created_at DESC, id DESC LIMIT :limit OFFSET :offset",
                filterParams(userId, after, now).addValue("limit", limit).addValue("offset", offset), VIEW);
    }

    public long count(UUID userId, boolean unreadOnly, Instant after, Instant now) {
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE " + filter(unreadOnly, after),
                filterParams(userId, after, now), Long.class);
        return total == null ? 0 : total;
    }

    /** @return 1 khi vừa đánh dấu đã đọc, 0 khi đã đọc trước đó hoặc không có (README DB notification) */
    public int markRead(UUID id, UUID userId, Instant at) {
        return jdbc.update("""
                UPDATE notifications SET read_at = :at
                WHERE id = :id AND user_id = :userId AND read_at IS NULL AND expires_at > :at
                """, new MapSqlParameterSource().addValue("id", id.toString()).addValue("userId", userId.toString())
                .addValue("at", Timestamp.from(at)));
    }

    public boolean exists(UUID id, UUID userId, Instant now) {
        Integer found = jdbc.queryForObject("""
                SELECT COUNT(*) FROM notifications WHERE id = :id AND user_id = :userId AND expires_at > :now
                """, new MapSqlParameterSource().addValue("id", id.toString()).addValue("userId", userId.toString())
                .addValue("now", Timestamp.from(now)), Integer.class);
        return found != null && found > 0;
    }

    public int markAllRead(UUID userId, Instant at) {
        return jdbc.update("""
                UPDATE notifications SET read_at = :at WHERE user_id = :userId AND read_at IS NULL AND expires_at > :at
                """, new MapSqlParameterSource().addValue("userId", userId.toString()).addValue("at", Timestamp.from(at)));
    }

    /** BR-NOTI-02: xóa tối đa limit thông báo đã quá expires_at; trả số dòng đã xóa. */
    public int deleteExpired(Instant now, int limit) {
        return jdbc.update("DELETE FROM notifications WHERE expires_at <= :now LIMIT :limit",
                new MapSqlParameterSource().addValue("now", Timestamp.from(now)).addValue("limit", limit));
    }

    private static String filter(boolean unreadOnly, Instant after) {
        return "user_id = :userId AND expires_at > :now" + (unreadOnly ? " AND read_at IS NULL" : "")
                + (after == null ? "" : " AND created_at > :after");
    }

    private static MapSqlParameterSource filterParams(UUID userId, Instant after, Instant now) {
        return new MapSqlParameterSource().addValue("userId", userId.toString()).addValue("now", Timestamp.from(now))
                .addValue("after", after == null ? null : Timestamp.from(after), java.sql.Types.TIMESTAMP);
    }

    private static MapSqlParameterSource params(UUID id, NewNotification notification, Instant at) {
        return new MapSqlParameterSource().addValue("id", id.toString())
                .addValue("userId", notification.userId().toString()).addValue("type", notification.type().name())
                .addValue("title", notification.title()).addValue("body", notification.body())
                .addValue("link", notification.link())
                .addValue("teamId", notification.teamId() == null ? null : notification.teamId().toString())
                .addValue("meetingId", notification.meetingId() == null ? null : notification.meetingId().toString())
                .addValue("taskId", notification.taskId() == null ? null : notification.taskId().toString())
                .addValue("sourceMessageId", notification.sourceMessageId().toString())
                .addValue("createdAt", Timestamp.from(at)).addValue("expiresAt", Timestamp.from(at.plus(RETENTION)));
    }

    private static UUID uuid(ResultSet row, String column) throws SQLException {
        String value = row.getString(column);
        return value == null ? null : UUID.fromString(value);
    }
}
