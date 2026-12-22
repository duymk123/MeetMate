package vn.meetmate.focus.repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import vn.meetmate.focus.dto.response.CatalogItem;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Đọc danh mục ứng dụng (app_catalog_items) và phiên bản danh mục (focus_settings.catalog_version).
 * Chỉ mục active = TRUE là có trong danh mục: xóa mục chỉ đặt active = FALSE (docs/database/focus/README.md).
 */
@Repository
public class AppCatalogQueries {
    private static final TypeReference<List<String>> STRINGS = new TypeReference<>() {};

    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper json;

    public AppCatalogQueries(NamedParameterJdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /**
     * Khóa dòng focus_settings global cho tới hết transaction. Mọi lần sửa danh mục lấy khóa này trước, nên hai admin
     * sửa cùng lúc không cùng thêm một tên tiến trình vào hai mục, và phiên bản danh mục tăng đúng một lần mỗi lần sửa.
     */
    public void lockCatalog() {
        if (jdbc.query("SELECT catalog_version FROM focus_settings WHERE config_key = 'global' FOR UPDATE", Map.of(),
                (row, index) -> row.getInt(1)).isEmpty()) {
            throw new IllegalStateException("focus_settings has no global row");
        }
    }

    /** Tăng phiên bản danh mục; không đổi version của cấu hình ngưỡng. Gọi sau lockCatalog. */
    public void bumpCatalogVersion() {
        jdbc.update("UPDATE focus_settings SET catalog_version = catalog_version + 1 WHERE config_key = 'global'",
                Map.of());
    }

    public Optional<Integer> catalogVersion() {
        return jdbc.query("SELECT catalog_version FROM focus_settings WHERE config_key = 'global'", Map.of(),
                (row, index) -> row.getInt(1)).stream().findFirst();
    }

    public List<CatalogItem> activeItems() {
        return jdbc.query("""
                SELECT item_key, display_name, category, process_names, window_title_keywords, is_system, version
                FROM app_catalog_items WHERE active = TRUE ORDER BY item_key
                """, Map.of(), (row, index) -> new CatalogItem(row.getString("item_key"),
                row.getString("display_name"), row.getString("category"), strings(row.getString("process_names")),
                strings(row.getString("window_title_keywords")), row.getBoolean("is_system"), row.getLong("version")));
    }

    /** Khóa đang dùng trong số khóa đã cho, đúng chữ hoa thường như đã lưu. */
    public Set<String> activeKeys(Collection<String> keys) {
        return new HashSet<>(jdbc.queryForList(
                "SELECT item_key FROM app_catalog_items WHERE active = TRUE AND item_key IN (:keys)",
                Map.of("keys", keys), String.class));
    }

    /** Tên hiển thị theo khóa, gồm cả mục đã tắt để cảnh báo cũ vẫn hiện được tên. */
    public Map<String, String> displayNames(Collection<String> keys) {
        if (keys.isEmpty()) {
            return Map.of();
        }
        Map<String, String> names = new HashMap<>();
        jdbc.query("SELECT item_key, display_name FROM app_catalog_items WHERE item_key IN (:keys)",
                Map.of("keys", keys), row -> {
                    names.put(row.getString("item_key"), row.getString("display_name"));
                });
        return names;
    }

    private List<String> strings(String value) {
        try {
            return List.copyOf(json.readValue(value, STRINGS));
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Invalid JSON array in app_catalog_items", error);
        }
    }
}
