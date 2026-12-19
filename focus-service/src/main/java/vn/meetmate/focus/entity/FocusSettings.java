package vn.meetmate.focus.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import vn.meetmate.focus.common.FocusLevel;
import vn.meetmate.focus.common.SignalType;

import java.util.Map;

/** Bảng focus_settings, một dòng global. Chỉ đọc; admin sửa ở UC-ADM-03, UC-ADM-04. */
@Entity
@Immutable
@Table(name = "focus_settings")
@Getter
@NoArgsConstructor
public class FocusSettings {
    public static final String GLOBAL = "global";

    @Id
    @Column(name = "config_key", nullable = false, length = 30)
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
}
