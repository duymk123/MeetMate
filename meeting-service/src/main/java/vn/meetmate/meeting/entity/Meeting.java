package vn.meetmate.meeting.entity;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import vn.meetmate.meeting.common.CallMode;
import vn.meetmate.meeting.common.CaptureMode;
import vn.meetmate.meeting.common.EndReason;
import vn.meetmate.meeting.common.FocusLevel;
import vn.meetmate.meeting.common.LlmMode;
import vn.meetmate.meeting.common.MeetingStatus;
import vn.meetmate.meeting.common.ProcessingFailureReason;
import vn.meetmate.meeting.common.ProcessingStatus;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Bảng meetings. Giá trị của nhóm (tên, múi giờ, chế độ LLM, thời gian lưu, chính sách giám sát) được chụp lúc
 * tạo (BR-MEET-03) và không đổi theo cài đặt nhóm sau đó. Cột của cuộc họp nhập chưa map: thêm khi làm
 * UC-MEET-10.
 */
@Entity
@Table(name = "meetings")
@Getter
@Setter
@NoArgsConstructor
public class Meeting extends BaseEntity {

    /** Sinh ở service trước khi ghi, để payload outbox và response dùng cùng id. */
    @Id
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, updatable = false, length = 36)
    private UUID id;

    /** UUID mềm sang team-service: không FK. */
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "team_id", nullable = false, updatable = false, length = 36)
    private UUID teamId;

    @Column(name = "team_name", nullable = false, length = 100)
    private String teamName;

    @Column(nullable = false, length = 64)
    private String timezone;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(length = 2000)
    private String description;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "host_id", nullable = false, length = 36)
    private UUID hostId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 10)
    private MeetingStatus status = MeetingStatus.SCHEDULED;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "capture_mode", nullable = false, length = 16)
    private CaptureMode captureMode = CaptureMode.PER_DEVICE;

    /** C18: gọi video trong MeetMate hay họp ở ngoài. */
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "call_mode", nullable = false, length = 10)
    private CallMode callMode = CallMode.EXTERNAL;

    @Column(name = "scheduled_start_at")
    private Instant scheduledStartAt;

    @Column(name = "expected_duration_minutes", nullable = false)
    private int expectedDurationMinutes = 60;

    @Column(name = "external_meeting_url", length = 500)
    private String externalMeetingUrl;

    /** Tăng khi chính sách đổi (BR-MEET-05). */
    @Column(name = "terms_version", nullable = false)
    private int termsVersion = 1;

    /** Được cập nhật khi SCHEDULED, chốt cùng điều khoản lúc bắt đầu. */
    @Column(name = "audio_retention_days")
    private Integer audioRetentionDays;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "llm_mode", nullable = false, length = 16)
    private LlmMode llmMode;

    @Column(name = "transcript_retention_days", nullable = false)
    private int transcriptRetentionDays;

    /** null là không tự xóa (C13). */
    @Column(name = "minutes_retention_days")
    private Integer minutesRetentionDays;

    @Column(name = "focus_enabled", nullable = false)
    private boolean focusEnabled;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "focus_level", nullable = false, length = 10)
    private FocusLevel focusLevel;

    @Column(name = "camera_enabled", nullable = false)
    private boolean cameraEnabled;

    /** Chép từ chính sách giám sát của nhóm lúc tạo. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "focus_app_exceptions", nullable = false, columnDefinition = "json")
    private List<String> focusAppExceptions = new ArrayList<>();

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "auto_end_at")
    private Instant autoEndAt;

    @Column(name = "ended_at")
    private Instant endedAt;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "end_reason", length = 16)
    private EndReason endReason;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "cancelled_by", length = 36)
    private UUID cancelledBy;

    @Column(name = "cancel_reason", length = 500)
    private String cancelReason;

    /** UC-MEET-10: recordings.id của ai-service, UNIQUE. */
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "recording_id", updatable = false, length = 36)
    private UUID recordingId;

    /** UC-MEET-10: lúc chủ trì tích ô "Tôi đã được những người trong file ghi âm đồng ý cho xử lý". */
    @Column(name = "import_consent_confirmed_at", updatable = false)
    private Instant importConsentConfirmedAt;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "processing_status", nullable = false, length = 16)
    private ProcessingStatus processingStatus = ProcessingStatus.NOT_STARTED;

    /** Lý do của processing.failed; xóa khi job chạy lại. */
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "processing_failure_reason", length = 30)
    private ProcessingFailureReason processingFailureReason;

    /** sequence lớn nhất đã nhận từ ai-service; message có sequence không lớn hơn bị bỏ (docs/kafka/events.md). */
    @Column(name = "processing_sequence", nullable = false)
    private int processingSequence;

    /** occurredAt của sự kiện xử lý gần nhất, là ProcessingState.updatedAt. */
    @Column(name = "processing_updated_at")
    private Instant processingUpdatedAt;

    /** Số lần chủ trì đã tạo lại tóm tắt, tối đa 5 (V11, UC-SUM-04). Chỉ tăng khi ai-service nhận yêu cầu. */
    @Column(name = "reprocess_count", nullable = false)
    private int reprocessCount;

    /** Header Idempotency-Key, UNIQUE theo (host_id, idempotency_key). */
    @Column(name = "idempotency_key", updatable = false, length = 100)
    private String idempotencyKey;

    /** SHA-256 của request, so khi gửi lại cùng key. */
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "request_hash", updatable = false, length = 64)
    private String requestHash;

    @Version
    @Column(nullable = false)
    private Long version;

    @OneToMany(mappedBy = "meeting", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("position")
    private List<AgendaItem> agenda = new ArrayList<>();

    @OneToMany(mappedBy = "meeting", cascade = CascadeType.ALL)
    private List<MeetingParticipant> participants = new ArrayList<>();

    /** Chỉ đọc: khoảng tạm dừng ghi qua MeetingPauseRepository để không đụng version của cuộc họp. */
    @OneToMany(mappedBy = "meeting")
    @OrderBy("pausedAtMs")
    private List<MeetingPause> pauses = new ArrayList<>();

    public void addAgendaItem(AgendaItem item) {
        item.setMeeting(this);
        agenda.add(item);
    }

    public void addParticipant(MeetingParticipant participant) {
        participant.setMeeting(this);
        participants.add(participant);
    }
}
