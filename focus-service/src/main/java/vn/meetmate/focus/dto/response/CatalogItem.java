package vn.meetmate.focus.dto.response;

import java.util.List;

/** Một mục danh mục ứng dụng (CatalogItem trong focus-service-openapi.yaml). system: mục MEETING có sẵn. */
public record CatalogItem(String itemKey, String displayName, String category, List<String> processNames,
                          List<String> windowTitleKeywords, boolean system, long version) {
}
