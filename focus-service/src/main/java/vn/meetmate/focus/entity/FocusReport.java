package vn.meetmate.focus.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * Bảng focus_reports: báo cáo của cuộc họp, tạo sau meeting.ended. Dòng này còn lại sau khi dữ liệu từng người bị
 * xóa.
 */
@Entity
@Table(name = "focus_reports")
@Getter
@Setter
@NoArgsConstructor
public class FocusReport extends BaseEntity {

    @Id
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "meeting_id", nullable = false, updatable = false, length = 36)
    private UUID meetingId;

    @Column(name = "generated_at", nullable = false, updatable = false)
    private Instant generatedAt;

    /** Từ mốc này không nhận giải trình mới (BR-FOCUS-05). */
    @Column(name = "dispute_deadline", nullable = false, updatable = false)
    private Instant disputeDeadline;

    /** Từ mốc này chủ trì không xử lý giải trình được nữa, dữ liệu từng người chờ job xóa. */
    @Column(name = "review_deadline", nullable = false, updatable = false)
    private Instant reviewDeadline;

    /** Ghi lúc xóa dữ liệu từng người; null khi chưa xóa. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "anonymous_summary", columnDefinition = "json")
    private AnonymousSummary anonymousSummary;

    /** Lúc đã xóa cảnh báo, giải trình và báo cáo từng người; null khi còn dữ liệu. */
    @Column(name = "purged_at")
    private Instant purgedAt;
}
