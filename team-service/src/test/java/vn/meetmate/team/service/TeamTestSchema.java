package vn.meetmate.team.service;

import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

final class TeamTestSchema {
    private TeamTestSchema() {}

    static void create(JdbcTemplate db) throws IOException {
        // Giữ các khóa UNIQUE và CHECK của migration; H2 dùng cú pháp cột tính toán riêng.
        // V2 chỉ chạy được trên MySQL (information_schema), nên thay CHECK vai trò ngay trong V1.
        String ddl = new ClassPathResource("db/migration/V1__init.sql").getContentAsString(StandardCharsets.UTF_8)
                .replace("CHECK (role IN ('OWNER','MEMBER'))", "CHECK (role IN ('OWNER','DEPUTY','SECRETARY','MEMBER'))");
        for (String sql : ddl.replaceAll("(?m)--[^\\r\\n]*", "").split(";")) {
            if (!sql.isBlank()) {
                db.execute(sql.replace(" STORED", "").replace(" COLLATE utf8mb4_bin", "").replaceAll("ENGINE=InnoDB.*", ""));
            }
        }
    }
}
