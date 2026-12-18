package vn.meetmate.focus.dto.response;

import java.util.List;

/** Kết quả GET /internal/app-catalog/items: khóa có trong danh mục và khóa không có, theo thứ tự gửi. */
public record CatalogCheckResult(List<String> found, List<String> missing) {
}
