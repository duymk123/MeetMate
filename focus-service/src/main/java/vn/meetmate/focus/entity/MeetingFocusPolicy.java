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
import java.util.List;
import java.util.UUID;

/**
 * Bảng meeting_focus_policies: chính sách đã khóa của cuộc họp. Mới map phần UC-FOCUS-06 đến 08 đọc; cột chính sách
 * (level, thresholds, enabled_signals...) thêm khi làm UC-FOCUS-01.
 */
@Entity
@Table(name = "meeting_focus_policies")
@Getter
@Setter
@NoArgsConstructor
public class MeetingFocusPolicy extends BaseEntity {

    @Id
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "meeting_id", nullable = false, updatable = false, length = 36)
    private UUID meetingId;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "host_id", nullable = false, length = 36)
    private UUID hostId;

    @Column(name = "meeting_title", nullable = false, length = 200)
    private String meetingTitle;

    @Column(name = "meeting_started_at", nullable = false)
    private Instant meetingStartedAt;

    /** null khi chưa nhận meeting.ended. */
    @Column(name = "meeting_ended_at")
    private Instant meetingEndedAt;

    /** Từ pauses của meeting.ended; null khi chưa kết thúc. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "meeting_pauses", columnDefinition = "json")
    private List<MeetingPause> meetingPauses;
}
