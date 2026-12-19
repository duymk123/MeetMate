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
import vn.meetmate.focus.common.FocusLevel;
import vn.meetmate.focus.common.MeetingStatus;
import vn.meetmate.focus.common.SignalType;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Bảng meeting_focus_policies: chính sách đã khóa của cuộc họp, tạo khi nhận meeting.started (UC-FOCUS-01). Phần
 * chính sách không đổi sau đó; chỉ trạng thái cuộc họp và liveSequence đổi.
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
    @Column(name = "team_id", nullable = false, updatable = false, length = 36)
    private UUID teamId;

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

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "meeting_status", nullable = false, length = 10)
    private MeetingStatus meetingStatus = MeetingStatus.LIVE;

    /** false: cuộc họp tắt giám sát, dòng này chỉ để từ chối mở phiên. */
    @Column(nullable = false, updatable = false)
    private boolean enabled;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, updatable = false, length = 10)
    private FocusLevel level;

    @Column(name = "camera_enabled", nullable = false, updatable = false)
    private boolean cameraEnabled;

    /** Không có S2, S3 khi cuộc họp tắt camera. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "enabled_signals", nullable = false, updatable = false, columnDefinition = "json")
    private List<SignalType> enabledSignals;

    /** Ngưỡng của mức, chép từ focus_settings.levels lúc cuộc họp bắt đầu. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, updatable = false, columnDefinition = "json")
    private Map<SignalType, Threshold> thresholds;

    /** Khóa mục danh mục không tính là ứng dụng ngoài cuộc họp. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "app_exceptions", nullable = false, updatable = false, columnDefinition = "json")
    private List<String> appExceptions;

    /** sequence của focus.live-status gửi gần nhất. */
    @Column(name = "live_sequence", nullable = false)
    private int liveSequence;

    @Version
    @Column(nullable = false)
    private Long version;
}
