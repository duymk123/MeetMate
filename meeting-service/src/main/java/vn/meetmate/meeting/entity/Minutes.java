package vn.meetmate.meeting.entity;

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
import vn.meetmate.meeting.common.MinutesStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * Bảng minutes: một dòng mỗi cuộc họp ENDED (máy trạng thái mục 9.3 SYSTEM-OVERVIEW). latest_version_number 0 là
 * biên bản rỗng chưa có phiên bản (UC-SUM-01 A2). expires_at là ended_at cộng minutes_retention_days, null là không
 * xóa (C13).
 */
@Entity
@Table(name = "minutes")
@Getter
@Setter
@NoArgsConstructor
public class Minutes extends BaseEntity {

    @Id
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, updatable = false, length = 36)
    private UUID id;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "meeting_id", nullable = false, updatable = false, length = 36)
    private UUID meetingId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 10)
    private MinutesStatus status = MinutesStatus.DRAFT;

    @Column(name = "latest_version_number", nullable = false)
    private int latestVersionNumber;

    @Column(name = "published_version_number")
    private Integer publishedVersionNumber;

    @Column(name = "published_at")
    private Instant publishedAt;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "published_by", length = 36)
    private UUID publishedBy;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "purged_at")
    private Instant purgedAt;

    @Version
    @Column(nullable = false)
    private Long version;

    public Minutes(UUID id, UUID meetingId, Instant expiresAt) {
        this.id = id;
        this.meetingId = meetingId;
        this.expiresAt = expiresAt;
    }
}
