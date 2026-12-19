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

/** Bảng focus_self_pauses: khoảng người tham gia tự tạm dừng giám sát (UC-FOCUS-02 A1, BR-FOCUS-08). */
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

    @Column(name = "paused_at", nullable = false)
    private Instant pausedAt;

    /** null khi đang tạm dừng. */
    @Column(name = "resumed_at")
    private Instant resumedAt;
}
