package vn.meetmate.focus.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import vn.meetmate.focus.common.FocusLevel;
import vn.meetmate.focus.common.SignalType;

import java.util.Map;
import java.util.UUID;

/**
 * Bảng focus_settings, một dòng global. Admin sửa ở UC-ADM-03, UC-ADM-04. Không ánh xạ catalog_version: cột này chỉ
 * đổi bằng câu UPDATE cộng thêm 1 trong AppCatalogQueries, để lưu ngưỡng không ghi đè lần tăng phiên bản danh mục
 * xảy ra cùng lúc, và sửa danh mục không làm đổi version của cấu hình.
 */
@Entity
@Table(name = "focus_settings")
@Getter
@Setter
@NoArgsConstructor
public class FocusSettings extends BaseEntity {
    public static final String GLOBAL = "global";

    @Id
    @Column(name = "config_key", nullable = false, updatable = false, length = 30)
    private String configKey;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "json")
    private Map<FocusLevel, Map<SignalType, Threshold>> levels;

    /** Số ngày được giải trình, tính từ lúc tạo báo cáo (BR-FOCUS-05). */
    @Column(name = "dispute_window_days", nullable = false)
    private int disputeWindowDays;

    /** Số ngày chủ trì có thêm để xử lý giải trình. */
    @Column(name = "review_window_days", nullable = false)
    private int reviewWindowDays;

    /** Admin sửa lần cuối; null với dòng seed. */
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "updated_by", length = 36)
    private UUID updatedBy;

    @Version
    @Column(nullable = false)
    private Long version;
}
