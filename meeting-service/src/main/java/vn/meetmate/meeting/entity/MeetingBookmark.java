package vn.meetmate.meeting.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * Bảng meeting_bookmarks (UC-MEET-08): mốc mili giây từ meetings.started_at. Không sửa, chỉ thêm và xóa cứng trước
 * khi cuộc họp kết thúc. Bảng không có updated_at nên không kế thừa BaseEntity.
 */
@Entity
@Table(name = "meeting_bookmarks")
@Getter
@NoArgsConstructor
public class MeetingBookmark {

    @Id
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, updatable = false, length = 36)
    private UUID id;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "meeting_id", nullable = false, updatable = false, length = 36)
    private UUID meetingId;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "created_by", nullable = false, updatable = false, length = 36)
    private UUID createdBy;

    @Column(name = "offset_ms", nullable = false, updatable = false)
    private long offsetMs;

    /** Không log (P13). */
    @Column(updatable = false, length = 200)
    private String note;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public MeetingBookmark(UUID id, UUID meetingId, UUID createdBy, long offsetMs, String note, Instant createdAt) {
        this.id = id;
        this.meetingId = meetingId;
        this.createdBy = createdBy;
        this.offsetMs = offsetMs;
        this.note = note;
        this.createdAt = createdAt;
    }
}
