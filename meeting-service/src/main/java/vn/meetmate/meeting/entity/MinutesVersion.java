package vn.meetmate.meeting.entity;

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
import vn.meetmate.meeting.common.MinutesSource;
import vn.meetmate.meeting.dto.MinutesContent;

import java.time.Instant;
import java.util.UUID;

/**
 * Bảng minutes_versions: chỉ thêm, không sửa (BR-SUM-03). Nguồn AI có ai_generation, dedup theo
 * (minutes_id, ai_generation). content là MinutesContent, không log (P13).
 */
@Entity
@Table(name = "minutes_versions")
@Getter
@NoArgsConstructor
public class MinutesVersion {

    @Id
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, updatable = false, length = 36)
    private UUID id;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "minutes_id", nullable = false, updatable = false, length = 36)
    private UUID minutesId;

    @Column(name = "version_number", nullable = false, updatable = false)
    private int versionNumber;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, updatable = false, length = 4)
    private MinutesSource source;

    /** null với nguồn AI. */
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "created_by", updatable = false, length = 36)
    private UUID createdBy;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, updatable = false, columnDefinition = "json")
    private MinutesContent content;

    @Column(name = "ai_generation", updatable = false)
    private Integer aiGeneration;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "ai_job_id", updatable = false, length = 36)
    private UUID aiJobId;

    @Column(name = "ai_prompt_version", updatable = false, length = 30)
    private String aiPromptVersion;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Phiên bản do ai-service tạo (summary.generated). */
    public static MinutesVersion fromAi(UUID minutesId, int versionNumber, MinutesContent content, int generation,
                                        UUID jobId, String promptVersion, Instant createdAt) {
        MinutesVersion version = new MinutesVersion();
        version.id = UUID.randomUUID();
        version.minutesId = minutesId;
        version.versionNumber = versionNumber;
        version.source = MinutesSource.AI;
        version.content = content;
        version.aiGeneration = generation;
        version.aiJobId = jobId;
        version.aiPromptVersion = promptVersion;
        version.createdAt = createdAt;
        return version;
    }

    /** Phiên bản chủ trì lưu (UC-SUM-03). Ý do chủ trì viết không bắt buộc có bằng chứng. */
    public static MinutesVersion fromHost(UUID minutesId, int versionNumber, MinutesContent content, UUID hostId,
                                          Instant createdAt) {
        MinutesVersion version = new MinutesVersion();
        version.id = UUID.randomUUID();
        version.minutesId = minutesId;
        version.versionNumber = versionNumber;
        version.source = MinutesSource.HOST;
        version.createdBy = hostId;
        version.content = content;
        version.createdAt = createdAt;
        return version;
    }
}
