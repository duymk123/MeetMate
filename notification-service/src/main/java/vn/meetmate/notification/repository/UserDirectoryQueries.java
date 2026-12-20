package vn.meetmate.notification.repository;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Đọc user_directory để tìm người nhận. Bảng do consumer user.registered dựng (NEN-NOTI-01); gặp userId chưa có thì
 * người gọi tra auth-service rồi lưu bằng saveIfAbsent (docs/database/notification/README.md).
 */
@Repository
public class UserDirectoryQueries {
    private final NamedParameterJdbcTemplate jdbc;

    public UserDirectoryQueries(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** @param email email chữ thường */
    public Optional<UUID> userIdByEmail(String email) {
        return jdbc.queryForList("SELECT user_id FROM user_directory WHERE email = :email ORDER BY synced_at DESC",
                Map.of("email", email), String.class).stream().findFirst().map(UUID::fromString);
    }

    public Optional<String> email(UUID userId) {
        return jdbc.queryForList("SELECT email FROM user_directory WHERE user_id = :userId",
                Map.of("userId", userId.toString()), String.class).stream().findFirst();
    }

    public Optional<String> displayName(UUID userId) {
        return jdbc.queryForList("SELECT display_name FROM user_directory WHERE user_id = :userId",
                Map.of("userId", userId.toString()), String.class).stream().findFirst();
    }

    /**
     * Ghi từ user.registered (NEN-NOTI-01): nguồn chính nên ghi đè bản đã lưu tạm từ auth-service. Message lặp đã bị
     * processed_events chặn trước khi tới đây.
     */
    public void upsert(UUID userId, String email, String displayName, Instant syncedAt) {
        var params = new MapSqlParameterSource().addValue("userId", userId.toString()).addValue("email", email)
                .addValue("displayName", displayName).addValue("syncedAt", Timestamp.from(syncedAt));
        int updated = jdbc.update("""
                UPDATE user_directory SET email = :email, display_name = :displayName, synced_at = :syncedAt
                WHERE user_id = :userId
                """, params);
        if (updated == 0) {
            jdbc.update("""
                    INSERT IGNORE INTO user_directory (user_id, email, display_name, synced_at)
                    VALUES (:userId, :email, :displayName, :syncedAt)
                    """, params);
        }
    }

    /** Không ghi đè dòng đã có: bản từ user.registered là nguồn chính. */
    public void saveIfAbsent(UUID userId, String email, String displayName, Instant syncedAt) {
        jdbc.update("""
                INSERT IGNORE INTO user_directory (user_id, email, display_name, synced_at)
                VALUES (:userId, :email, :displayName, :syncedAt)
                """, new MapSqlParameterSource().addValue("userId", userId.toString()).addValue("email", email)
                .addValue("displayName", displayName).addValue("syncedAt", Timestamp.from(syncedAt)));
    }
}
