package vn.meetmate.focus.controller;

import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Dựng schema cho test từ các migration thật trên H2 chế độ MySQL. */
final class FocusTestSchema {

    private FocusTestSchema() {
    }

    static void create(JdbcTemplate db) throws IOException {
        // Hai lớp test cùng cấu hình dùng chung một context, nên chung một database.
        if (db.queryForObject("SELECT COUNT(*) FROM information_schema.tables WHERE LOWER(table_name) = 'focus_reports'",
                Integer.class) > 0) {
            return;
        }
        for (String sql : statements("V1__init.sql")) {
            // H2 không có JSON_LENGTH và từ khóa STORED; các ràng buộc còn lại giữ nguyên.
            db.execute(sql.replaceAll("(?m)^\\s*CHECK \\(JSON_LENGTH\\([^\\r\\n]*$", "")
                    .replace(") STORED", ")")
                    .replaceAll("ENGINE=InnoDB.*", ""));
        }
        // V6__camera_thresholds.sql dùng JSON_SET, H2 không có: kiểm trên MySQL.
        for (String migration : new String[]{"V2__seed_catalog.sql", "V3__meeting_pauses.sql",
                "V4__self_pause_kind.sql", "V5__warning_auto_ended.sql"}) {
            for (String sql : statements(migration)) {
                // H2 lưu chuỗi vào cột JSON thành một chuỗi JSON nếu không ghi rõ FORMAT JSON.
                db.execute(sql.replaceAll("('\\{\"LIGHT\".*\\}')", "$1 FORMAT JSON"));
            }
        }
    }

    private static String[] statements(String migration) throws IOException {
        return new ClassPathResource("db/migration/" + migration).getContentAsString(StandardCharsets.UTF_8)
                .replaceAll("(?m)--[^\\r\\n]*", "").split(";\\s*(\\r?\\n|$)");
    }
}
