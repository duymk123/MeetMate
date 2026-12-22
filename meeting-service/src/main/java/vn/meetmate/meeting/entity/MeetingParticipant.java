package vn.meetmate.meeting.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import vn.meetmate.meeting.common.ParticipantRole;
import vn.meetmate.meeting.common.ParticipantStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * Bảng meeting_participants: người được mời và trạng thái trong phòng. Mỗi cuộc họp đúng một HOST
 * (uk_meeting_participants_host trên cột sinh host_slot, không map).
 */
@Entity
@Table(name = "meeting_participants")
@Getter
@Setter
@NoArgsConstructor
public class MeetingParticipant extends BaseEntity {

    @Id
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, updatable = false, length = 36)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "meeting_id", nullable = false, updatable = false)
    private Meeting meeting;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "user_id", nullable = false, updatable = false, length = 36)
    private UUID userId;

    /** Chụp lúc mời, cập nhật khi người đó vào phòng. */
    @Column(name = "display_name", nullable = false, length = 50)
    private String displayName;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 12)
    private ParticipantRole role;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 10)
    private ParticipantStatus status = ParticipantStatus.INVITED;

    /** Theo capture_mode: HOST_LOOPBACK, ROOM chỉ máy chủ trì gửi audio (UC-MEET-05 A2). */
    @Column(name = "sends_audio", nullable = false)
    private boolean sendsAudio = true;

    /** MeetMate đang gửi audio từ máy người này (UC-MEET-05 A6). Chỉ có nghĩa khi JOINED; vào phòng thì về false. */
    @Column(name = "mic_on", nullable = false)
    private boolean micOn;

    /** MeetMate đang mở camera trên máy người này để giám sát. Chỉ có nghĩa khi JOINED. */
    @Column(name = "camera_on", nullable = false)
    private boolean cameraOn;

    @Column(name = "first_joined_at")
    private Instant firstJoinedAt;

    @Column(name = "last_joined_at")
    private Instant lastJoinedAt;

    /** Desktop gửi mỗi 30 giây khi JOINED; quá 2 phút thì scheduler chuyển LEFT (UC-MEET-05 A4). */
    @Column(name = "last_heartbeat_at")
    private Instant lastHeartbeatAt;

    @Column(name = "left_at")
    private Instant leftAt;

    /** Có khi status là REMOVED (CHECK của bảng). */
    @Column(name = "removed_at")
    private Instant removedAt;

    @Version
    @Column(nullable = false)
    private Long version;

    public MeetingParticipant(UUID id, UUID userId, String displayName, ParticipantRole role, boolean sendsAudio) {
        this.id = id;
        this.userId = userId;
        this.displayName = displayName;
        this.role = role;
        this.sendsAudio = sendsAudio;
    }
}
