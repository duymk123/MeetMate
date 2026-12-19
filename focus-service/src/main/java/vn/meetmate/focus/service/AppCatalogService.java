package vn.meetmate.focus.service;

import vn.meetmate.focus.dto.response.AppCatalog;
import vn.meetmate.focus.dto.response.CatalogCheckResult;

import java.util.List;

/** Danh mục ứng dụng: desktop tải để phân loại cửa sổ, team-service kiểm ngoại lệ của nhóm (UC-TEAM-06). */
public interface AppCatalogService {
    /** Số khóa tối đa một lần kiểm (maxItems của GET /internal/app-catalog/items). */
    int MAX_CHECK_KEYS = 50;

    AppCatalog catalog();

    CatalogCheckResult check(List<String> keys);
}
