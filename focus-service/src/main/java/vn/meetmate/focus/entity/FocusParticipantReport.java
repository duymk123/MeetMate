package vn.meetmate.focus.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import vn.meetmate.focus.common.SignalType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Bảng focus_participant_reports: số liệu của một người trong báo cáo. Cảnh báo DISMISSED không tính. */
@Entity
@Table(name = "focus_participant_reports")
@Getter
@Setter
@NoArgsConstructor
public class FocusParticipantReport {

    @Id
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, updatable = false, length = 36)
    private UUID id;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "meeting_id", nullable = false, updatable = false, length = 36)
    private UUID meetingId;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "user_id", nullable = false, updatable = false, length = 36)
    private UUID userId;

    @Column(name = "display_name", nullable = false, length = 50)
    private String displayName;

    @Column(name = "monitored_seconds", nullable = false)
    private int monitoredSeconds;

    @Column(name = "self_paused_seconds", nullable = false)
    private int selfPausedSeconds;

    @Column(name = "focus_ratio", nullable = false, precision = 4, scale = 3)
    private BigDecimal focusRatio;

    /** Chỉ có khóa của tín hiệu có cảnh báo. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "warning_counts", nullable = false, columnDefinition = "json")
    private Map<SignalType, Integer> warningCounts;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "distracted_seconds", nullable = false, columnDefinition = "json")
    private Map<SignalType, Integer> distractedSeconds;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "unavailable_signals", nullable = false, columnDefinition = "json")
    private List<SignalType> unavailableSignals;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
