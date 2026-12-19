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
        for (String sql : statements("V1__init.sql")) {
            // H2 không có JSON_LENGTH và từ khóa STORED; các ràng buộc còn lại giữ nguyên.
            db.execute(sql.replaceAll("(?m)^\\s*CHECK \\(JSON_LENGTH\\([^\\r\\n]*$", "")
                    .replace(") STORED", ")")
                    .replaceAll("ENGINE=InnoDB.*", ""));
        }
        for (String migration : new String[]{"V2__seed_catalog.sql", "V3__meeting_pauses.sql"}) {
            for (String sql : statements(migration)) {
                db.execute(sql);
            }
        }
    }

    private static String[] statements(String migration) throws IOException {
        return new ClassPathResource("db/migration/" + migration).getContentAsString(StandardCharsets.UTF_8)
                .replaceAll("(?m)--[^\\r\\n]*", "").split(";\\s*(\\r?\\n|$)");
    }
}
