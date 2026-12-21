package vn.meetmate.focus.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import vn.meetmate.focus.common.AppCategory;

import java.util.List;

/**
 * Body thêm và sửa mục danh mục (CatalogItem trong OpenAPI). system chỉ đọc, client gửi kèm thì bỏ qua. version bắt
 * buộc khi sửa, service kiểm. Phải có ít nhất một tên tiến trình hoặc từ khóa, và không trùng mục khác: service kiểm.
 */
public record CatalogItemRequest(@NotNull @Pattern(regexp = "[a-z0-9-]{2,50}") String itemKey,
                                 @NotBlank @Size(max = 100) String displayName,
                                 @NotNull AppCategory category,
                                 @NotNull @Size(max = 20) List<@NotBlank @Size(max = 100) String> processNames,
                                 @NotNull @Size(max = 20) List<@NotBlank @Size(max = 100) String> windowTitleKeywords,
                                 Long version) {
}
