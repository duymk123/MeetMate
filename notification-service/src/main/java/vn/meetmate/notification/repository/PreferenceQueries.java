package vn.meetmate.notification.repository;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import vn.meetmate.notification.common.NotificationType;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;

/**
 * notification_preferences: chỉ lưu loại người dùng đã đổi khác mặc định (README DB notification). Không có dòng là
 * dùng mặc định của NotificationType.
 */
@Repository
public class PreferenceQueries {
    public record Stored(boolean email, boolean osNotification) {}

    private final NamedParameterJdbcTemplate jdbc;

    public PreferenceQueries(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Các dòng đã lưu của một người; loại lạ (bản cũ hơn code) bị bỏ qua. */
    public Map<NotificationType, Stored> find(UUID userId) {
        Map<NotificationType, Stored> result = new EnumMap<>(NotificationType.class);
        jdbc.query("""
                SELECT type, email_enabled, os_notification_enabled FROM notification_preferences WHERE user_id = :userId
                """, Map.of("userId", userId.toString()), row -> {
            for (NotificationType type : NotificationType.values()) {
                if (type.name().equals(row.getString("type"))) {
                    result.put(type, new Stored(row.getBoolean("email_enabled"),
                            row.getBoolean("os_notification_enabled")));
                }
            }
        });
        return result;
    }

    /** Ghi đè lựa chọn của một loại. Gọi trong transaction. */
    public void save(UUID userId, NotificationType type, Stored value, Instant at) {
        delete(userId, type);
        jdbc.update("""
                INSERT INTO notification_preferences (user_id, type, email_enabled, os_notification_enabled, updated_at)
                VALUES (:userId, :type, :email, :os, :at)
                """, new MapSqlParameterSource().addValue("userId", userId.toString()).addValue("type", type.name())
                .addValue("email", value.email()).addValue("os", value.osNotification())
                .addValue("at", Timestamp.from(at)));
    }

    /** Về mặc định: xóa dòng. */
    public void delete(UUID userId, NotificationType type) {
        jdbc.update("DELETE FROM notification_preferences WHERE user_id = :userId AND type = :type",
                Map.of("userId", userId.toString(), "type", type.name()));
    }
}
