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
import vn.meetmate.focus.common.AppCategory;
import vn.meetmate.focus.common.SignalType;
import vn.meetmate.focus.common.WarningStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Bảng focus_warnings. Chỉ giữ mã tín hiệu, nhóm và khóa mục danh mục, không có tên cửa sổ hay tiến trình
 * (BR-FOCUS-01). duration_sec là generated column, không map.
 */
@Entity
@Table(name = "focus_warnings")
@Getter
@Setter
@NoArgsConstructor
public class FocusWarning extends BaseEntity {

    @Id
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, updatable = false, length = 36)
    private UUID id;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "session_id", nullable = false, updatable = false, length = 36)
    private UUID sessionId;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "meeting_id", nullable = false, updatable = false, length = 36)
    private UUID meetingId;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "user_id", nullable = false, updatable = false, length = 36)
    private UUID userId;

    /** Desktop sinh; gửi lại sau mất mạng không tạo cảnh báo thứ hai. */
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "client_event_id", nullable = false, updatable = false, length = 36)
    private UUID clientEventId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "signal_type", nullable = false, updatable = false, length = 20)
    private SignalType signalType;

    /** Chỉ có với S1. */
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "app_category", updatable = false, length = 16)
    private AppCategory appCategory;

    @Column(name = "catalog_item_key", updatable = false, length = 50)
    private String catalogItemKey;

    /** Lúc tín hiệu bắt đầu, không phải lúc vượt ngưỡng. */
    @Column(name = "started_at", nullable = false, updatable = false)
    private Instant startedAt;

    /** null khi tín hiệu chưa kết thúc. */
    @Column(name = "ended_at")
    private Instant endedAt;

    /** endedAt do server đặt lúc đóng phiên: máy người dùng còn được báo lại mốc sớm hơn. */
    @Column(name = "auto_ended", nullable = false)
    private boolean autoEnded;

    /** Mili giây từ lúc cuộc họp bắt đầu. */
    @Column(name = "offset_ms", nullable = false, updatable = false)
    private long offsetMs;

    @Column(nullable = false, updatable = false, precision = 4, scale = 3)
    private BigDecimal confidence;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 12)
    private WarningStatus status = WarningStatus.RAISED;

    @Column(name = "acknowledged_at")
    private Instant acknowledgedAt;

    @Version
    @Column(nullable = false)
    private Long version;
}
