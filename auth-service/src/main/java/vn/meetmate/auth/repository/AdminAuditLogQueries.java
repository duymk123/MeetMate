package vn.meetmate.auth.repository;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.UUID;

/** admin_audit_logs: chỉ thêm, không sửa (UC-ADM-01, cách ghi của BR-ADM-03). details là JSON đã dựng sẵn. */
@Repository
public class AdminAuditLogQueries {
    public static final String USER_DISABLED = "USER_DISABLED";
    public static final String USER_ENABLED = "USER_ENABLED";

    private final NamedParameterJdbcTemplate jdbc;

    public AdminAuditLogQueries(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(UUID adminId, String action, UUID targetUserId, String detailsJson, Instant at) {
        jdbc.update("""
                INSERT INTO admin_audit_logs (id, admin_id, action, target_user_id, details, created_at)
                VALUES (:id, :adminId, :action, :target, :details, :at)
                """, new MapSqlParameterSource().addValue("id", UUID.randomUUID().toString())
                .addValue("adminId", adminId.toString()).addValue("action", action)
                .addValue("target", targetUserId.toString()).addValue("details", detailsJson)
                .addValue("at", DbTime.utc(at)));
    }
}
