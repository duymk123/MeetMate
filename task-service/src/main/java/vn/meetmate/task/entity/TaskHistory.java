package vn.meetmate.task.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import vn.meetmate.task.common.HistoryKind;

import java.time.Instant;
import java.util.UUID;

/** Bảng task_history (BR-TASK-06): chỉ thêm. changedBy null khi hệ thống đổi. */
@Entity
@Table(name = "task_history")
@Getter
@NoArgsConstructor
public class TaskHistory {

    @Id
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, updatable = false, length = 36)
    private UUID id;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "task_id", nullable = false, updatable = false, length = 36)
    private UUID taskId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, updatable = false, length = 16)
    private HistoryKind kind;

    /** title, description, assigneeId, dueAt, priority, status. */
    @Column(updatable = false, length = 16)
    private String field;

    @Column(name = "old_value", updatable = false, length = 2000)
    private String oldValue;

    @Column(name = "new_value", updatable = false, length = 2000)
    private String newValue;

    @Column(updatable = false, length = 1000)
    private String note;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "changed_by", updatable = false, length = 36)
    private UUID changedBy;

    @Column(name = "changed_at", nullable = false, updatable = false)
    private Instant changedAt;

    public static TaskHistory created(UUID taskId, UUID changedBy, Instant at) {
        return entry(taskId, HistoryKind.CREATED, null, null, null, changedBy, at);
    }

    public static TaskHistory field(UUID taskId, String field, String oldValue, String newValue, UUID changedBy,
                                    Instant at) {
        return entry(taskId, HistoryKind.FIELD_CHANGED, field, oldValue, newValue, changedBy, at);
    }

    public static TaskHistory status(UUID taskId, String oldValue, String newValue, UUID changedBy, Instant at) {
        return status(taskId, oldValue, newValue, null, changedBy, at);
    }

    /** note là lý do mở lại hoặc hủy (UC-TASK-05 A1, A2). */
    public static TaskHistory status(UUID taskId, String oldValue, String newValue, String note, UUID changedBy,
                                     Instant at) {
        TaskHistory history = entry(taskId, HistoryKind.STATUS_CHANGED, "status", oldValue, newValue, changedBy, at);
        history.note = note;
        return history;
    }

    /** Ghi chú tiến độ, không đổi trạng thái (UC-TASK-05 A3). */
    public static TaskHistory note(UUID taskId, String note, UUID changedBy, Instant at) {
        TaskHistory history = entry(taskId, HistoryKind.NOTE, null, null, null, changedBy, at);
        history.note = note;
        return history;
    }

    private static TaskHistory entry(UUID taskId, HistoryKind kind, String field, String oldValue, String newValue,
                                     UUID changedBy, Instant at) {
        TaskHistory history = new TaskHistory();
        history.id = UUID.randomUUID();
        history.taskId = taskId;
        history.kind = kind;
        history.field = field;
        history.oldValue = oldValue;
        history.newValue = newValue;
        history.changedBy = changedBy;
        history.changedAt = at;
        return history;
    }
}
