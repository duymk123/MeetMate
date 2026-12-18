package vn.meetmate.auth.repository;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Bảng user_profiles (docs/database/auth). id là sub của Keycloak. email luôn chữ thường (BR-AUTH-02). status là bản
 * sao trạng thái enabled của Keycloak.
 */
@Repository
public class UserProfileQueries {
    private static final String COLUMNS = """
            id, email, full_name, display_name, avatar_object_key, status, created_at, version
            """;
    private static final RowMapper<Profile> PROFILE = (row, index) -> new Profile(
            UUID.fromString(row.getString("id")), row.getString("email"), row.getString("full_name"),
            row.getString("display_name"), row.getString("avatar_object_key"), row.getString("status"),
            DbTime.instant(row, "created_at"), row.getLong("version"));

    private final NamedParameterJdbcTemplate jdbc;

    public UserProfileQueries(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Profile> findById(UUID id) {
        return jdbc.query("SELECT " + COLUMNS + " FROM user_profiles WHERE id = :id",
                Map.of("id", id.toString()), PROFILE).stream().findFirst();
    }

    /** @param email đã chuyển chữ thường */
    public Optional<Profile> findByEmail(String email) {
        return jdbc.query("SELECT " + COLUMNS + " FROM user_profiles WHERE email = :email",
                Map.of("email", email), PROFILE).stream().findFirst();
    }

    /** Hồ sơ mới khi đăng ký (UC-AUTH-01 bước 7). Trùng email thì DuplicateKeyException (uk_user_profiles_email). */
    public void insert(UUID id, String email, String fullName, String displayName, Instant at) {
        jdbc.update("""
                INSERT INTO user_profiles (id, email, full_name, display_name, status, created_at, updated_at, version)
                VALUES (:id, :email, :fullName, :displayName, 'ACTIVE', :at, :at, 0)
                """, new MapSqlParameterSource().addValue("id", id.toString()).addValue("email", email)
                .addValue("fullName", fullName).addValue("displayName", displayName).addValue("at", DbTime.utc(at)));
    }

    /** Đăng nhập thành công (UC-AUTH-02). Không tăng version: đây không phải sửa hồ sơ. */
    public void touchLastLogin(String email, Instant at) {
        jdbc.update("UPDATE user_profiles SET last_login_at = :at WHERE email = :email",
                new MapSqlParameterSource().addValue("at", DbTime.utc(at)).addValue("email", email));
    }

    /** Một dòng user_profiles. avatarObjectKey là key trên bucket meetmate-avatars, null khi chưa có ảnh. */
    public record Profile(UUID id, String email, String fullName, String displayName, String avatarObjectKey,
                          String status, Instant createdAt, long version) {
        public boolean disabled() {
            return "DISABLED".equals(status);
        }
    }
}
