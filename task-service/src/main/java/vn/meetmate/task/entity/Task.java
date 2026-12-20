package vn.meetmate.task.entity;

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
import vn.meetmate.task.common.Priority;
import vn.meetmate.task.common.TaskOrigin;
import vn.meetmate.task.common.TaskStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * Bảng tasks. Tên nhóm và cuộc họp nguồn được chụp lúc tạo, không tra lại (database/task README). Đổi due_at thì
 * đặt lại hai cờ nhắc hạn (V13) qua {@link #changeDueAt}.
 */
@Entity
@Table(name = "tasks")
@Getter
@Setter
@NoArgsConstructor
public class Task extends BaseEntity {

    @Id
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, updatable = false, length = 36)
    private UUID id;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "team_id", nullable = false, updatable = false, length = 36)
    private UUID teamId;

    @Column(name = "team_name", nullable = false, updatable = false, length = 100)
    private String teamName;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(length = 2000)
    private String description;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 12)
    private TaskStatus status;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 6)
    private Priority priority = Priority.MEDIUM;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "assignee_id", length = 36)
    private UUID assigneeId;

    @Column(name = "due_at")
    private Instant dueAt;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, updatable = false, length = 10)
    private TaskOrigin origin;

    /** null với việc AI trích xuất. */
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "created_by", updatable = false, length = 36)
    private UUID createdBy;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "meeting_id", updatable = false, length = 36)
    private UUID meetingId;

    @Column(name = "meeting_title", updatable = false, length = 200)
    private String meetingTitle;

    @Column(name = "meeting_started_at", updatable = false)
    private Instant meetingStartedAt;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "meeting_host_id", updatable = false, length = 36)
    private UUID meetingHostId;

    @Column(name = "ai_generation", updatable = false)
    private Integer aiGeneration;

    @Column(name = "ai_item_key", updatable = false, length = 50)
    private String aiItemKey;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "reviewed_by", length = 36)
    private UUID reviewedBy;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    /** UC-TASK-07 đặt khi đã nhắc gần hạn; null khi chưa nhắc với hạn hiện tại. */
    @Column(name = "due_soon_notified_at")
    private Instant dueSoonNotifiedAt;

    @Column(name = "overdue_notified_at")
    private Instant overdueNotifiedAt;

    @Column(name = "idempotency_key", updatable = false, length = 100)
    private String idempotencyKey;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "request_hash", updatable = false, length = 64)
    private String requestHash;

    @Version
    @Column(nullable = false)
    private Long version;

    /** Cuộc họp nguồn chụp lúc tạo; dùng làm trường chung của các topic task.*. */
    public void setMeeting(UUID meetingId, String title, Instant startedAt, UUID hostId) {
        this.meetingId = meetingId;
        this.meetingTitle = title;
        this.meetingStartedAt = startedAt;
        this.meetingHostId = hostId;
    }

    /** Đổi hạn và đặt lại cờ nhắc hạn để UC-TASK-07 nhắc theo hạn mới (UC-TASK-04 bước 3, V13). */
    public void changeDueAt(Instant dueAt) {
        this.dueAt = dueAt;
        this.dueSoonNotifiedAt = null;
        this.overdueNotifiedAt = null;
    }
}
