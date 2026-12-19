package vn.meetmate.focus.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import vn.meetmate.focus.common.DisputeDecision;

import java.time.Instant;
import java.util.UUID;

/** Bảng warning_disputes: khóa chính là warning_id nên mỗi cảnh báo tối đa một giải trình (UC-FOCUS-07 E2). */
@Entity
@Table(name = "warning_disputes")
@Getter
@Setter
@NoArgsConstructor
public class WarningDispute extends BaseEntity {

    @Id
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "warning_id", nullable = false, updatable = false, length = 36)
    private UUID warningId;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "meeting_id", nullable = false, updatable = false, length = 36)
    private UUID meetingId;

    /** Người giải trình. */
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "user_id", nullable = false, updatable = false, length = 36)
    private UUID userId;

    @Column(nullable = false, updatable = false, length = 1000)
    private String reason;

    @Column(name = "submitted_at", nullable = false, updatable = false)
    private Instant submittedAt;

    /** null khi chủ trì chưa xử lý. */
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(length = 8)
    private DisputeDecision decision;

    @Column(length = 500)
    private String response;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "resolved_by", length = 36)
    private UUID resolvedBy;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Version
    @Column(nullable = false)
    private Long version;
}
