package vn.meetmate.focus.entity;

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
import vn.meetmate.focus.common.AppCategory;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Bảng app_catalog_items, dùng khi admin sửa danh mục (UC-ADM-03). Phần đọc cho desktop và team-service đi qua
 * AppCatalogQueries. Xóa mục chỉ đặt active = FALSE để cảnh báo cũ vẫn hiện được tên.
 */
@Entity
@Table(name = "app_catalog_items")
@Getter
@Setter
@NoArgsConstructor
public class AppCatalogItem extends BaseEntity {

    @Id
    @Column(name = "item_key", nullable = false, updatable = false, length = 50)
    private String itemKey;

    @Column(name = "display_name", nullable = false, length = 100)
    private String displayName;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 16)
    private AppCategory category;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "process_names", nullable = false, columnDefinition = "json")
    private List<String> processNames = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "window_title_keywords", nullable = false, columnDefinition = "json")
    private List<String> windowTitleKeywords = new ArrayList<>();

    /** Mục nhóm MEETING có sẵn, không xóa được (BR-FOCUS-06). Chỉ đặt trong migration. */
    @Column(name = "is_system", nullable = false, updatable = false)
    private boolean system;

    @Column(nullable = false)
    private boolean active;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "updated_by", length = 36)
    private UUID updatedBy;

    @Version
    @Column(nullable = false)
    private Long version;
}
