package vn.meetmate.meeting.repository;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import vn.meetmate.meeting.common.StatsPeriod;
import vn.meetmate.meeting.service.impl.MeetingStatsServiceImpl;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Dùng MySQL riêng, schema nam18_stats trống. Flyway tạo bảng và Spring rollback dữ liệu sau test. */
@EnabledIfEnvironmentVariable(named = "NAM18_MYSQL_PORT", matches = "[0-9]+")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@DataJpaTest(showSql = false, properties = {
        "spring.datasource.url=jdbc:mysql://127.0.0.1:${NAM18_MYSQL_PORT}/nam18_stats?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true",
        "spring.datasource.username=root",
        "spring.datasource.password=${NAM18_MYSQL_PASSWORD}",
        "spring.flyway.enabled=true"
})
class MeetingStatsMysqlTest {
    @Autowired JdbcTemplate db;
    @Autowired MeetingRepository meetings;
    @Autowired MinutesRepository minutes;
    @Autowired PlatformTransactionManager transactions;

    @Test
    void countsBothCreationBoundariesIndependentlyOfWhenMeetingsEnded() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-22T00:00:00Z"), ZoneOffset.UTC);
        var service = new MeetingStatsServiceImpl(meetings, minutes, clock, transactions);
        insert("ENDED", "2026-12-14 23:59:59.999999");
        insert("LIVE", "2026-12-15 00:00:00");
        insert("PAUSED", "2026-12-16 00:00:00");
        insert("ENDED", "2026-12-17 00:00:00");
        insert("CANCELLED", "2026-12-18 00:00:00");
        insert("SCHEDULED", "2026-12-19 00:00:00");
        insert("SCHEDULED", "2026-12-22 00:00:00");
        insert("SCHEDULED", "2026-12-22 00:00:00.000001");

        var stats = service.stats(StatsPeriod.DAYS_7);
        assertThat(stats.byStatus()).containsExactlyInAnyOrderEntriesOf(Map.of(
                "SCHEDULED", 2L, "LIVE", 1L, "PAUSED", 1L, "ENDED", 1L, "CANCELLED", 1L));
        assertThat(stats.meetingsHeld()).isEqualTo(2);
    }

    private void insert(String status, String createdAt) {
        boolean ended = status.equals("ENDED");
        db.update("""
                INSERT INTO meetings (id, team_id, team_name, timezone, title, host_id, status,
                    llm_mode, transcript_retention_days, focus_enabled, focus_level, focus_app_exceptions,
                    created_at, updated_at, scheduled_start_at, started_at, ended_at, end_reason, cancelled_at)
                VALUES (UUID(), UUID(), 'Test', 'UTC', 'Test', UUID(), ?,
                    'INTERNAL', 30, FALSE, 'LIGHT', JSON_ARRAY(), ?, ?, ?, ?, ?, ?, ?)
                """, status, createdAt, createdAt, createdAt,
                ended || status.equals("LIVE") || status.equals("PAUSED") ? "2026-12-20 10:00:00" : null,
                ended ? "2026-12-20 10:30:00" : null, ended ? "HOST_ENDED" : null,
                status.equals("CANCELLED") ? createdAt : null);
    }
}
