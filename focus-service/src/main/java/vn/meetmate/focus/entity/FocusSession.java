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
import vn.meetmate.focus.common.CloseReason;
import vn.meetmate.focus.common.SessionStatus;
import vn.meetmate.focus.common.SignalType;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Bảng focus_sessions: mỗi người một phiên giám sát trong một cuộc họp, vào lại phòng thì mở lại phiên cũ. Chỉ
 * FocusSessionLifecycle đổi trạng thái để số giây cộng dồn luôn khớp.
 */
@Entity
@Table(name = "focus_sessions")
@Getter
@Setter
@NoArgsConstructor
public class FocusSession extends BaseEntity {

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

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 12)
    private SessionStatus status = SessionStatus.ACTIVE;

    /** Tín hiệu máy này không đo được, ví dụ không có quyền camera (UC-FOCUS-02 E1, E2). */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "unavailable_signals", nullable = false, columnDefinition = "json")
    private List<SignalType> unavailableSignals;

    @Column(name = "app_version", length = 30)
    private String appVersion;

    /** Lần mở đầu tiên; mở lại không đổi giá trị này. */
    @Column(name = "opened_at", nullable = false, updatable = false)
    private Instant openedAt;

    /** Mốc bắt đầu khoảng ACTIVE hiện tại, hoặc gần nhất khi phiên không ACTIVE. */
    @Column(name = "last_activated_at", nullable = false)
    private Instant lastActivatedAt;

    /** null khi phiên chưa đóng; mở lại thì về null. */
    @Column(name = "closed_at")
    private Instant closedAt;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "close_reason", length = 16)
    private CloseReason closeReason;

    /** Tổng các khoảng ACTIVE đã xong. Chưa trừ thời gian cuộc họp PAUSED. */
    @Column(name = "monitored_seconds", nullable = false)
    private int monitoredSeconds;

    @Column(name = "self_paused_seconds", nullable = false)
    private int selfPausedSeconds;

    @Version
    @Column(nullable = false)
    private Long version;
}
