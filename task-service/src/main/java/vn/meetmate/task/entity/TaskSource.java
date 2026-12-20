package vn.meetmate.task.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Bảng task_sources: bằng chứng của việc AI trích xuất (UC-TASK-01 bước 5). Trích đoạn lưu ở đây nên còn sau khi
 * phiên âm bị xóa (C13). Chỉ thêm, xóa theo tasks (ON DELETE CASCADE).
 */
@Entity
@Table(name = "task_sources")
@Getter
@NoArgsConstructor
public class TaskSource {

    @Id
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "task_id", nullable = false, updatable = false, length = 36)
    private UUID taskId;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "meeting_id", nullable = false, updatable = false, length = 36)
    private UUID meetingId;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "ai_job_id", nullable = false, updatable = false, length = 36)
    private UUID aiJobId;

    @Column(name = "prompt_version", nullable = false, updatable = false, length = 30)
    private String promptVersion;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "segment_ids", nullable = false, updatable = false, columnDefinition = "json")
    private List<UUID> segmentIds;

    /** Nội dung phiên âm: không log (P13). */
    @Column(nullable = false, updatable = false, length = 2000)
    private String quote;

    @Column(name = "speaker_name", nullable = false, updatable = false, length = 50)
    private String speakerName;

    @Column(name = "start_ms", nullable = false, updatable = false)
    private long startMs;

    @Column(nullable = false, updatable = false, precision = 4, scale = 3)
    private BigDecimal confidence;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "suggested_assignee_id", updatable = false, length = 36)
    private UUID suggestedAssigneeId;

    @Column(name = "suggested_assignee_name", updatable = false, length = 50)
    private String suggestedAssigneeName;

    @Column(name = "original_due_text", updatable = false, length = 200)
    private String originalDueText;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public TaskSource(UUID taskId, UUID meetingId, UUID aiJobId, String promptVersion, List<UUID> segmentIds,
                      String quote, String speakerName, long startMs, BigDecimal confidence,
                      UUID suggestedAssigneeId, String suggestedAssigneeName, String originalDueText,
                      Instant createdAt) {
        this.taskId = taskId;
        this.meetingId = meetingId;
        this.aiJobId = aiJobId;
        this.promptVersion = promptVersion;
        this.segmentIds = segmentIds;
        this.quote = quote;
        this.speakerName = speakerName;
        this.startMs = startMs;
        this.confidence = confidence;
        this.suggestedAssigneeId = suggestedAssigneeId;
        this.suggestedAssigneeName = suggestedAssigneeName;
        this.originalDueText = originalDueText;
        this.createdAt = createdAt;
    }
}
