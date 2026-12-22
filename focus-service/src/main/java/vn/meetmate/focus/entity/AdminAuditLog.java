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
import java.util.UUID;

/** Bảng admin_audit_logs: chỉ thêm, không sửa (BR-ADM-03). details là JSON {"before": .., "after": ..}. */
@Entity
@Table(name = "admin_audit_logs")
@Getter
@Setter
@NoArgsConstructor
public class AdminAuditLog {
    public static final String SETTINGS_UPDATED = "SETTINGS_UPDATED";
    public static final String CATALOG_ITEM_CREATED = "CATALOG_ITEM_CREATED";
    public static final String CATALOG_ITEM_UPDATED = "CATALOG_ITEM_UPDATED";
    public static final String CATALOG_ITEM_DELETED = "CATALOG_ITEM_DELETED";

    @Id
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, updatable = false, length = 36)
    private UUID id;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "admin_id", nullable = false, updatable = false, length = 36)
    private UUID adminId;

    @Column(nullable = false, updatable = false, length = 30)
    private String action;

    /** 'global' hoặc item_key. */
    @Column(name = "target_key", nullable = false, updatable = false, length = 50)
    private String targetKey;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "json", updatable = false)
    private String details;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
