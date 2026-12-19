package vn.meetmate.focus.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import vn.meetmate.focus.common.PauseKind;

import java.time.Instant;
import java.util.UUID;

/**
 * Bảng focus_self_pauses: khoảng phiên không được giám sát, do người tham gia tự tạm dừng (UC-FOCUS-02 A1,
 * BR-FOCUS-08) hoặc do rời phòng rồi vào lại.
 */
@Entity
@Table(name = "focus_self_pauses")
@Getter
@Setter
@NoArgsConstructor
public class FocusSelfPause {

    @Id
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, updatable = false, length = 36)
    private UUID id;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "session_id", nullable = false, updatable = false, length = 36)
    private UUID sessionId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, updatable = false, length = 10)
    private PauseKind kind = PauseKind.SELF;

    @Column(name = "paused_at", nullable = false)
    private Instant pausedAt;

    /** null khi đang tự tạm dừng. Khoảng ABSENT luôn có giá trị. */
    @Column(name = "resumed_at")
    private Instant resumedAt;
}
