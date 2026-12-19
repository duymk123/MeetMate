package vn.meetmate.notification.repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * meeting_reminders (docs/database/notification): một dòng mỗi cuộc họp, lời nhắc MEETING_REMINDER 15 phút trước giờ
 * họp. Message có meetingVersion không lớn hơn bản đã lưu thì bỏ qua. Gọi trong transaction của consumer hoặc
 * scheduler.
 */
@Repository
public class MeetingReminderQueries {
    /** 08-notification.md: nhắc 15 phút trước giờ họp. */
    public static final Duration LEAD_TIME = Duration.ofMinutes(15);

    public record Reminder(UUID meetingId, long meetingVersion, UUID teamId, String title, String timezone,
                           Instant scheduledStartAt, List<UUID> recipientIds) {}

    private record Stored(long meetingVersion, Instant scheduledStartAt, String status) {}

    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper json;

    public MeetingReminderQueries(NamedParameterJdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /**
     * Ghi lịch nhắc theo bản mới của cuộc họp (README DB notification). Giờ họp đổi thì tính lại remind_at và về
     * PENDING; giờ giữ nguyên thì giữ trạng thái (lời nhắc đã gửi không gửi lại). Lịch đã CANCELLED giữ nguyên.
     */
    public void upsert(Reminder reminder, Instant now) {
        Optional<Stored> stored = jdbc.query("""
                SELECT meeting_version, scheduled_start_at, status FROM meeting_reminders
                WHERE meeting_id = :meetingId FOR UPDATE
                """, Map.of("meetingId", reminder.meetingId().toString()), (row, index) -> new Stored(
                row.getLong("meeting_version"), row.getTimestamp("scheduled_start_at").toInstant(),
                row.getString("status"))).stream().findFirst();
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("meetingId", reminder.meetingId().toString())
                .addValue("version", reminder.meetingVersion()).addValue("teamId", reminder.teamId().toString())
                .addValue("title", reminder.title()).addValue("timezone", reminder.timezone())
                .addValue("start", Timestamp.from(reminder.scheduledStartAt()))
                .addValue("remindAt", Timestamp.from(reminder.scheduledStartAt().minus(LEAD_TIME)))
                .addValue("recipients", toJson(reminder.recipientIds())).addValue("now", Timestamp.from(now));
        if (stored.isEmpty()) {
            jdbc.update("""
                    INSERT INTO meeting_reminders (meeting_id, meeting_version, team_id, title, timezone,
                                                   scheduled_start_at, remind_at, recipient_ids, status, created_at,
                                                   updated_at)
                    VALUES (:meetingId, :version, :teamId, :title, :timezone, :start, :remindAt, :recipients,
                            'PENDING', :now, :now)
                    """, params);
            return;
        }
        Stored current = stored.get();
        if (current.meetingVersion() >= reminder.meetingVersion() || "CANCELLED".equals(current.status())) return;
        boolean moved = !current.scheduledStartAt().equals(reminder.scheduledStartAt());
        jdbc.update("""
                UPDATE meeting_reminders
                SET meeting_version = :version, title = :title, timezone = :timezone, scheduled_start_at = :start,
                    remind_at = :remindAt, recipient_ids = :recipients, updated_at = :now
                """ + (moved ? ", status = 'PENDING', sent_at = NULL" : "") + " WHERE meeting_id = :meetingId", params);
    }

    /** Hủy lời nhắc chưa gửi khi cuộc họp bị hủy hoặc đã bắt đầu. */
    public int cancel(UUID meetingId, long meetingVersion, Instant now) {
        return jdbc.update("""
                UPDATE meeting_reminders SET status = 'CANCELLED', meeting_version = :version, updated_at = :now
                WHERE meeting_id = :meetingId AND status = 'PENDING' AND meeting_version < :version
                """, new MapSqlParameterSource().addValue("meetingId", meetingId.toString())
                .addValue("version", meetingVersion).addValue("now", Timestamp.from(now)));
    }

    /** Khóa một lời nhắc đến hạn; instance khác bỏ qua dòng đang bị khóa (FOR UPDATE SKIP LOCKED). */
    public Optional<Reminder> lockNextDue(Instant now) {
        return jdbc.query("""
                SELECT meeting_id, meeting_version, team_id, title, timezone, scheduled_start_at, recipient_ids
                FROM meeting_reminders WHERE status = 'PENDING' AND remind_at <= :now
                ORDER BY remind_at LIMIT 1 FOR UPDATE SKIP LOCKED
                """, Map.of("now", Timestamp.from(now)), (row, index) -> new Reminder(
                UUID.fromString(row.getString("meeting_id")), row.getLong("meeting_version"),
                UUID.fromString(row.getString("team_id")), row.getString("title"), row.getString("timezone"),
                row.getTimestamp("scheduled_start_at").toInstant(), fromJson(row.getString("recipient_ids"))))
                .stream().findFirst();
    }

    /** @param status SENT hoặc SKIPPED */
    public void finish(UUID meetingId, String status, Instant now) {
        jdbc.update("""
                UPDATE meeting_reminders SET status = :status, sent_at = :sentAt, updated_at = :now
                WHERE meeting_id = :meetingId
                """, new MapSqlParameterSource().addValue("meetingId", meetingId.toString())
                .addValue("status", status).addValue("now", Timestamp.from(now))
                .addValue("sentAt", "SENT".equals(status) ? Timestamp.from(now) : null, java.sql.Types.TIMESTAMP));
    }

    /** Dọn lịch nhắc đã xong (không còn PENDING) cập nhật trước before; trả số dòng đã xóa. */
    public int deleteFinishedBefore(Instant before, int limit) {
        return jdbc.update("""
                DELETE FROM meeting_reminders WHERE status <> 'PENDING' AND updated_at < :before LIMIT :limit
                """, new MapSqlParameterSource().addValue("before", Timestamp.from(before)).addValue("limit", limit));
    }

    private String toJson(List<UUID> ids) {
        try {
            return json.writeValueAsString(ids);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Không ghi được recipient_ids", error);
        }
    }

    private List<UUID> fromJson(String value) {
        try {
            return json.readValue(value, new TypeReference<List<UUID>>() {});
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("recipient_ids hỏng", error);
        }
    }
}
