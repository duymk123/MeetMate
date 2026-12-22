package vn.meetmate.meeting.repository;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** UC-MEET-05 A6 trên MySQL riêng, cùng schema trống với MeetingStatsMysqlTest. Spring rollback dữ liệu sau test. */
@EnabledIfEnvironmentVariable(named = "NAM18_MYSQL_PORT", matches = "[0-9]+")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@DataJpaTest(showSql = false, properties = {
        "spring.datasource.url=jdbc:mysql://127.0.0.1:${NAM18_MYSQL_PORT}/nam18_stats?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true",
        "spring.datasource.username=root",
        "spring.datasource.password=${NAM18_MYSQL_PASSWORD}",
        "spring.flyway.enabled=true"
})
class ParticipantMediaMysqlTest {
    @Autowired JdbcTemplate db;
    @Autowired MeetingParticipantRepository participants;

    @Test
    void updatesOnlyJoinedParticipantsWhoseMediaChangedAndResetsOnRejoin() {
        UUID id = UUID.randomUUID();
        String meeting = UUID.randomUUID().toString();
        db.update("""
                INSERT INTO meetings (id, team_id, team_name, timezone, title, host_id, status, llm_mode,
                    transcript_retention_days, focus_enabled, focus_level, focus_app_exceptions, created_at,
                    updated_at, scheduled_start_at)
                VALUES (?, UUID(), 'Test', 'UTC', 'Test', UUID(), 'SCHEDULED', 'INTERNAL', 30, FALSE, 'LIGHT',
                    JSON_ARRAY(), NOW(6), NOW(6), NOW(6))
                """, meeting);
        db.update("""
                INSERT INTO meeting_participants (id, meeting_id, user_id, display_name, role, status, created_at,
                    updated_at) VALUES (?, ?, UUID(), 'Minh', 'PARTICIPANT', 'INVITED', NOW(6), NOW(6))
                """, id.toString(), meeting);

        assertThat(participants.updateMedia(id, true, true)).isZero();
        Instant now = Instant.parse("2026-12-23T03:00:00Z");
        assertThat(participants.markJoined(id, now)).isEqualTo(1);
        long version = participants.findById(id).orElseThrow().getVersion();

        assertThat(participants.updateMedia(id, true, false)).isEqualTo(1);
        assertThat(participants.updateMedia(id, true, false)).isZero();
        assertThat(participants.updateMedia(id, true, true)).isEqualTo(1);
        var joined = participants.findById(id).orElseThrow();
        assertThat(joined.isMicOn()).isTrue();
        assertThat(joined.isCameraOn()).isTrue();
        assertThat(joined.getVersion()).isEqualTo(version);

        participants.markLeft(id, now);
        participants.markJoined(id, now);
        var rejoined = participants.findById(id).orElseThrow();
        assertThat(rejoined.isMicOn()).isFalse();
        assertThat(rejoined.isCameraOn()).isFalse();
    }
}
