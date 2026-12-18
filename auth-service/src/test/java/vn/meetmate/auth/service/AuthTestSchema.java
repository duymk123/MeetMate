package vn.meetmate.auth.service;

import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Schema H2 dựng từ V1__init.sql, giữ các khóa UNIQUE và CHECK; H2 dùng cú pháp cột tính toán riêng. */
final class AuthTestSchema {
    private AuthTestSchema() {
    }

    static void create(JdbcTemplate db) throws IOException {
        String ddl = new ClassPathResource("db/migration/V1__init.sql").getContentAsString(StandardCharsets.UTF_8);
        for (String sql : ddl.replaceAll("(?m)--[^\\r\\n]*", "").split(";")) {
            if (!sql.isBlank()) {
                db.execute(sql.replace(" STORED", "").replace(" COLLATE utf8mb4_bin", "")
                        .replaceAll("ENGINE=InnoDB.*", ""));
            }
        }
    }

    /** Hồ sơ đang hoạt động; trả userId. */
    static UUID insertProfile(JdbcTemplate db, String email, String fullName, String displayName) {
        UUID id = UUID.randomUUID();
        db.update("""
                INSERT INTO user_profiles (id, email, full_name, display_name, status, created_at, updated_at, version)
                VALUES (?, ?, ?, ?, 'ACTIVE', TIMESTAMP '2026-12-13 02:00:00', TIMESTAMP '2026-12-13 02:00:00', 0)
                """, id.toString(), email, fullName, displayName);
        return id;
    }

    static void disable(JdbcTemplate db, UUID id) {
        db.update("""
                UPDATE user_profiles SET status = 'DISABLED', disabled_at = TIMESTAMP '2026-12-14 02:00:00',
                    disabled_reason = 'Vi phạm quy định' WHERE id = ?
                """, id.toString());
    }
}
