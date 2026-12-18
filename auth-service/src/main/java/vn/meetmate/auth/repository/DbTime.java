package vn.meetmate.auth.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

/**
 * Cột DATETIME(6) lưu giờ UTC (docs/database/README.md, dòng "Thời gian"). Đọc, ghi bằng LocalDateTime theo UTC để không
 * phụ thuộc múi giờ của JVM hay cách driver đổi Timestamp.
 */
final class DbTime {
    private DbTime() {
    }

    static LocalDateTime utc(Instant at) {
        return at == null ? null : LocalDateTime.ofInstant(at, ZoneOffset.UTC);
    }

    static Instant instant(ResultSet row, String column) throws SQLException {
        LocalDateTime value = row.getObject(column, LocalDateTime.class);
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }
}
