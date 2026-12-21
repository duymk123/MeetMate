package vn.meetmate.auth.repository;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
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

    /** Hồ sơ theo danh sách id cho /internal/users/batch; id không có thì không có dòng. */
    public List<Profile> findAllById(Collection<UUID> ids) {
        if (ids.isEmpty()) return List.of();
        return jdbc.query("SELECT " + COLUMNS + " FROM user_profiles WHERE id IN (:ids)",
                Map.of("ids", ids.stream().map(UUID::toString).toList()), PROFILE);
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

    /** Khóa dòng hồ sơ tới hết transaction, khi đổi ảnh đại diện. */
    public Optional<Profile> findByIdForUpdate(UUID id) {
        return jdbc.query("SELECT " + COLUMNS + " FROM user_profiles WHERE id = :id FOR UPDATE",
                Map.of("id", id.toString()), PROFILE).stream().findFirst();
    }

    /**
     * Sửa họ tên, tên hiển thị theo version (UC-AUTH-05 bước 3). Trường null giữ nguyên. Trả 0 khi version đã đổi hoặc
     * không có hồ sơ.
     */
    public int update(UUID id, String fullName, String displayName, long version, Instant at) {
        return jdbc.update("""
                UPDATE user_profiles SET full_name = COALESCE(:fullName, full_name),
                    display_name = COALESCE(:displayName, display_name), updated_at = :at, version = version + 1
                WHERE id = :id AND version = :version
                """, new MapSqlParameterSource().addValue("id", id.toString()).addValue("fullName", fullName)
                .addValue("displayName", displayName).addValue("version", version).addValue("at", DbTime.utc(at)));
    }

    /** Đổi ảnh đại diện; tăng version vì hồ sơ đã đổi. */
    public void setAvatar(UUID id, String objectKey, Instant at) {
        jdbc.update("""
                UPDATE user_profiles SET avatar_object_key = :key, updated_at = :at, version = version + 1 WHERE id = :id
                """, new MapSqlParameterSource().addValue("id", id.toString()).addValue("key", objectKey)
                .addValue("at", DbTime.utc(at)));
    }

    /** Đăng nhập thành công (UC-AUTH-02). Không tăng version: đây không phải sửa hồ sơ. */
    public void touchLastLogin(String email, Instant at) {
        jdbc.update("UPDATE user_profiles SET last_login_at = :at WHERE email = :email",
                new MapSqlParameterSource().addValue("at", DbTime.utc(at)).addValue("email", email));
    }

    private static final String ADMIN_COLUMNS = """
            id, email, full_name, display_name, status, created_at, disabled_at, disabled_by, disabled_reason,
            last_login_at
            """;
    private static final RowMapper<AdminRow> ADMIN_ROW = (row, index) -> new AdminRow(
            UUID.fromString(row.getString("id")), row.getString("email"), row.getString("full_name"),
            row.getString("display_name"), row.getString("status"), DbTime.instant(row, "created_at"),
            DbTime.instant(row, "disabled_at"),
            row.getString("disabled_by") == null ? null : UUID.fromString(row.getString("disabled_by")),
            row.getString("disabled_reason"), DbTime.instant(row, "last_login_at"));

    /**
     * Trang người dùng cho admin (UC-ADM-01 bước 1). q tìm trong họ tên hoặc email, không phân biệt hoa thường; null là
     * không lọc. orderBy là mệnh đề ORDER BY đã kiểm ở service, chỉ gồm tên cột cho phép.
     */
    public List<AdminRow> search(String q, String status, String orderBy, int offset, int limit) {
        return jdbc.query("SELECT " + ADMIN_COLUMNS + " FROM user_profiles WHERE " + adminFilter(q, status)
                        + " ORDER BY " + orderBy + " LIMIT :limit OFFSET :offset",
                adminParams(q, status).addValue("limit", limit).addValue("offset", offset), ADMIN_ROW);
    }

    public long count(String q, String status) {
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM user_profiles WHERE " + adminFilter(q, status),
                adminParams(q, status), Long.class);
        return total == null ? 0 : total;
    }

    public Optional<AdminRow> findAdminRow(UUID id) {
        return jdbc.query("SELECT " + ADMIN_COLUMNS + " FROM user_profiles WHERE id = :id",
                Map.of("id", id.toString()), ADMIN_ROW).stream().findFirst();
    }

    /**
     * ACTIVE sang DISABLED, lưu người khóa và lý do (UC-ADM-01 bước 4). Không tăng version vì không phải sửa hồ sơ.
     * @return 1 khi vừa khóa, 0 khi đã bị khóa trước đó
     */
    public int disable(UUID id, UUID adminId, String reason, Instant at) {
        return jdbc.update("""
                UPDATE user_profiles SET status = 'DISABLED', disabled_at = :at, disabled_by = :adminId,
                    disabled_reason = :reason, updated_at = :at
                WHERE id = :id AND status = 'ACTIVE'
                """, new MapSqlParameterSource().addValue("id", id.toString()).addValue("adminId", adminId.toString())
                .addValue("reason", reason).addValue("at", DbTime.utc(at)));
    }

    /** DISABLED sang ACTIVE, xóa thông tin khóa; lịch sử nằm ở admin_audit_logs. @return 1 khi vừa mở khóa */
    public int enable(UUID id, Instant at) {
        return jdbc.update("""
                UPDATE user_profiles SET status = 'ACTIVE', disabled_at = NULL, disabled_by = NULL,
                    disabled_reason = NULL, updated_at = :at
                WHERE id = :id AND status = 'DISABLED'
                """, new MapSqlParameterSource().addValue("id", id.toString()).addValue("at", DbTime.utc(at)));
    }

    /** Thống kê UC-ADM-05: tổng hồ sơ, hồ sơ tạo từ since, hồ sơ đang bị khóa. */
    public long[] stats(Instant since) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) AS total,
                       COALESCE(SUM(CASE WHEN created_at >= :since THEN 1 ELSE 0 END), 0) AS created,
                       COALESCE(SUM(CASE WHEN status = 'DISABLED' THEN 1 ELSE 0 END), 0) AS disabled
                FROM user_profiles
                """, Map.of("since", DbTime.utc(since)), (row, index) -> new long[]{row.getLong("total"),
                row.getLong("created"), row.getLong("disabled")});
    }

    private static String adminFilter(String q, String status) {
        return "1 = 1" + (q == null ? "" : " AND (LOWER(full_name) LIKE :q ESCAPE '!' OR email LIKE :q ESCAPE '!')")
                + (status == null ? "" : " AND status = :status");
    }

    private static MapSqlParameterSource adminParams(String q, String status) {
        String pattern = q == null ? null
                : "%" + q.toLowerCase(java.util.Locale.ROOT).replace("!", "!!").replace("%", "!%").replace("_", "!_")
                + "%";
        return new MapSqlParameterSource().addValue("q", pattern).addValue("status", status);
    }

    /** Dòng user_profiles cho API admin. disabledBy là admin đã khóa. */
    public record AdminRow(UUID id, String email, String fullName, String displayName, String status,
                           Instant createdAt, Instant disabledAt, UUID disabledBy, String disabledReason,
                           Instant lastLoginAt) {
    }

    /** Một dòng user_profiles. avatarObjectKey là key trên bucket meetmate-avatars, null khi chưa có ảnh. */
    public record Profile(UUID id, String email, String fullName, String displayName, String avatarObjectKey,
                          String status, Instant createdAt, long version) {
        public boolean disabled() {
            return "DISABLED".equals(status);
        }
    }
}
