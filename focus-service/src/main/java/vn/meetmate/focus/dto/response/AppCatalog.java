package vn.meetmate.focus.dto.response;

import java.util.List;

/** Danh mục ứng dụng đang dùng, kèm phiên bản để desktop cache (AppCatalog trong OpenAPI). */
public record AppCatalog(int catalogVersion, List<CatalogItem> items) {
}
