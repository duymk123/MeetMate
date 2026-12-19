package vn.meetmate.meeting.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.UUID;

/**
 * Bảng meeting_pauses: mốc tạm dừng, tiếp tục (UC-MEET-07), mili giây từ meetings.started_at. resumed_at_ms null
 * khi đang tạm dừng, hoặc khi cuộc họp kết thúc lúc đang tạm dừng. Đúng một khoảng đang mở mỗi cuộc họp
 * (uk_meeting_pauses_open trên cột sinh open_slot, không map).
 */
@Entity
@Table(name = "meeting_pauses")
@Getter
@Setter
@NoArgsConstructor
public class MeetingPause extends BaseEntity {

    @Id
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, updatable = false, length = 36)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "meeting_id", nullable = false, updatable = false)
    private Meeting meeting;

    @Column(name = "paused_at_ms", nullable = false, updatable = false)
    private long pausedAtMs;

    @Column(name = "resumed_at_ms")
    private Long resumedAtMs;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "paused_by", nullable = false, updatable = false, length = 36)
    private UUID pausedBy;

    public MeetingPause(UUID id, Meeting meeting, long pausedAtMs, UUID pausedBy) {
        this.id = id;
        this.meeting = meeting;
        this.pausedAtMs = pausedAtMs;
        this.pausedBy = pausedBy;
    }
}
