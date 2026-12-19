package vn.meetmate.notification.repository;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import vn.meetmate.notification.common.NotificationType;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Hàng đợi email_deliveries (BR-NOTI-04). template_data là JSON đã định dạng sẵn để điền template. */
@Repository
public class EmailDeliveryQueries {
    public record NewEmail(UUID notificationId, UUID userId, String toEmail, NotificationType type,
                           String templateKey, String templateData, UUID sourceMessageId) {}

    public record DueEmail(UUID id, String toEmail, String templateKey, String templateData, int attempts) {}

    private final NamedParameterJdbcTemplate jdbc;

    public EmailDeliveryQueries(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void enqueue(NewEmail email, Instant at) {
        jdbc.update("""
                INSERT INTO email_deliveries (id, notification_id, user_id, to_email, type, template_key, template_data,
                                              source_message_id, status, attempts, next_attempt_at, created_at,
                                              updated_at)
                VALUES (:id, :notificationId, :userId, :toEmail, :type, :templateKey, :templateData, :sourceMessageId,
                        'PENDING', 0, :at, :at, :at)
                """, new MapSqlParameterSource().addValue("id", UUID.randomUUID().toString())
                .addValue("notificationId", email.notificationId() == null ? null : email.notificationId().toString())
                .addValue("userId", email.userId() == null ? null : email.userId().toString())
                .addValue("toEmail", email.toEmail()).addValue("type", email.type().name())
                .addValue("templateKey", email.templateKey()).addValue("templateData", email.templateData())
                .addValue("sourceMessageId", email.sourceMessageId().toString()).addValue("at", Timestamp.from(at)));
    }

    /** Email lời mời nhóm gửi tới người chưa có tài khoản (user_id NULL), mới nhất trước. */
    public record PendingInvitation(UUID sourceMessageId, String templateData, Instant createdAt) {}

    /** Lời mời nhóm tới email này khi chưa có tài khoản, tạo từ since trở đi (V05: lời mời hiệu lực 7 ngày). */
    public List<PendingInvitation> pendingInvitations(String email, Instant since) {
        return jdbc.query("""
                SELECT source_message_id, template_data, created_at FROM email_deliveries
                WHERE to_email = :email AND type = 'TEAM_INVITED' AND user_id IS NULL AND created_at >= :since
                ORDER BY created_at DESC, id
                """, new MapSqlParameterSource().addValue("email", email).addValue("since", Timestamp.from(since)),
                (row, index) -> new PendingInvitation(UUID.fromString(row.getString("source_message_id")),
                        row.getString("template_data"), row.getTimestamp("created_at").toInstant()));
    }

    /** Dọn email_deliveries tạo trước before (README DB notification: giữ 30 ngày); trả số dòng đã xóa. */
    public int deleteCreatedBefore(Instant before, int limit) {
        return jdbc.update("DELETE FROM email_deliveries WHERE created_at < :before LIMIT :limit",
                new MapSqlParameterSource().addValue("before", Timestamp.from(before)).addValue("limit", limit));
    }

    /** Khóa một email PENDING đến hạn; instance khác bỏ qua dòng đang bị khóa. Gọi trong transaction. */
    public Optional<DueEmail> lockNextDue(Instant now) {
        return jdbc.query("""
                SELECT id, to_email, template_key, template_data, attempts FROM email_deliveries
                WHERE status = 'PENDING' AND next_attempt_at <= :now
                ORDER BY next_attempt_at LIMIT 1 FOR UPDATE SKIP LOCKED
                """, Map.of("now", Timestamp.from(now)), (row, index) -> new DueEmail(
                UUID.fromString(row.getString("id")), row.getString("to_email"), row.getString("template_key"),
                row.getString("template_data"), row.getInt("attempts"))).stream().findFirst();
    }

    public void markSent(UUID id, int attempts, Instant at) {
        jdbc.update("""
                UPDATE email_deliveries SET status = 'SENT', attempts = :attempts, sent_at = :at, last_error = NULL,
                       updated_at = :at
                WHERE id = :id
                """, new MapSqlParameterSource().addValue("id", id.toString()).addValue("attempts", attempts)
                .addValue("at", Timestamp.from(at)));
    }

    /** @param nextAttemptAt null thì hết lượt, chuyển FAILED */
    public void markAttemptFailed(UUID id, int attempts, String error, Instant nextAttemptAt, Instant at) {
        jdbc.update("""
                UPDATE email_deliveries
                SET status = :status, attempts = :attempts, last_error = :error,
                    next_attempt_at = COALESCE(:nextAttemptAt, next_attempt_at), updated_at = :at
                WHERE id = :id
                """, new MapSqlParameterSource().addValue("id", id.toString())
                .addValue("status", nextAttemptAt == null ? "FAILED" : "PENDING").addValue("attempts", attempts)
                .addValue("error", error)
                .addValue("nextAttemptAt", nextAttemptAt == null ? null : Timestamp.from(nextAttemptAt),
                        java.sql.Types.TIMESTAMP)
                .addValue("at", Timestamp.from(at)));
    }
}
