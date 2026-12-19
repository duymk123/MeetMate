package vn.meetmate.notification.service;

import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

/** Dựng schema từ migration thật trên H2 chế độ MySQL và đọc message mẫu của hợp đồng Kafka. */
final class NotificationTestSupport {
    private NotificationTestSupport() {
    }

    static void createSchema(JdbcTemplate db) throws IOException {
        String ddl = new ClassPathResource("db/migration/V1__init.sql").getContentAsString(StandardCharsets.UTF_8);
        for (String sql : ddl.replaceAll("(?m)--[^\\r\\n]*", "").split(";")) {
            if (!sql.isBlank()) {
                // H2 không đọc chuỗi vào cột JSON như MySQL nên test lưu JSON dạng văn bản; CHECK còn lại giữ nguyên.
                db.execute(sql.replace(" COLLATE utf8mb4_bin", "").replace(" JSON NOT NULL", " VARCHAR(4000) NOT NULL")
                        .replaceAll("ENGINE=InnoDB.*", ""));
            }
        }
    }

    static void clear(JdbcTemplate db) {
        for (String table : new String[]{"email_deliveries", "notifications", "notification_preferences",
                "user_directory", "processed_events", "meeting_reminders"}) {
            db.update("DELETE FROM " + table);
        }
    }

    /** File trong docs/kafka/samples; Maven chạy test ở thư mục module. */
    static String sample(String topic) throws IOException {
        return Files.readString(Path.of("..", "docs", "kafka", "samples", topic + ".json"), StandardCharsets.UTF_8);
    }

    /** Clock chỉnh được để kiểm hạn thử lại. */
    static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void set(Instant instant) {
            now = instant;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
