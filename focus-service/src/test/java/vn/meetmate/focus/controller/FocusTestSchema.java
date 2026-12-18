package vn.meetmate.focus.controller;

import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Set;

/** Dựng các bảng cần cho test từ migration thật trên H2 chế độ MySQL, rồi chạy seed V2. */
final class FocusTestSchema {
    private static final Set<String> TABLES = Set.of("focus_settings", "app_catalog_items");

    private FocusTestSchema() {
    }

    static void create(JdbcTemplate db) throws IOException {
        for (String sql : statements("db/migration/V1__init.sql")) {
            String table = sql.replaceFirst("(?s)^\\s*CREATE TABLE (\\w+).*", "$1");
            if (TABLES.contains(table)) {
                // H2 không có JSON_LENGTH; các CHECK còn lại giữ nguyên.
                db.execute(sql.replaceAll("(?m)^\\s*CHECK \\(JSON_LENGTH\\([^\\r\\n]*$", "")
                        .replaceAll("ENGINE=InnoDB.*", ""));
            }
        }
        for (String sql : statements("db/migration/V2__seed_catalog.sql")) {
            db.execute(sql);
        }
    }

    private static String[] statements(String path) throws IOException {
        return new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8)
                .replaceAll("(?m)--[^\\r\\n]*", "").split(";\\s*(\\r?\\n|$)");
    }
}
