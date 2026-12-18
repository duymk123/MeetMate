package vn.meetmate.team.client;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import vn.meetmate.team.common.ErrorCode;
import vn.meetmate.team.exception.BusinessException;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/** Kiểm khóa ngoại lệ ứng dụng với danh mục của focus-service: GET /internal/app-catalog/items (NEN-FOCUS-01). */
@Component
public class FocusCatalog {
    private record CheckResult(List<String> found, List<String> missing) {}

    private final RestClient focus;

    public FocusCatalog(@Qualifier("focusServiceClient") RestClient focus) {
        this.focus = focus;
    }

    /**
     * @param keys tối đa 50 khóa đã đúng dạng itemKey, không trùng
     * @return các khóa không có trong danh mục, theo thứ tự gửi
     */
    public List<String> missing(Collection<String> keys) {
        try {
            CheckResult result = focus.get()
                    .uri(builder -> builder.path("/internal/app-catalog/items")
                            .queryParam("keys", String.join(",", keys)).build())
                    .retrieve().body(CheckResult.class);
            if (result == null || result.found() == null) throw unavailable();
            // Chỉ tin danh sách found: khóa nào không được báo là có thì coi là không có.
            var found = new HashSet<>(result.found().stream().filter(Objects::nonNull).toList());
            return keys.stream().filter(key -> !found.contains(key)).toList();
        } catch (RestClientException error) {
            throw unavailable();
        }
    }

    private static BusinessException unavailable() {
        return new BusinessException(ErrorCode.FOCUS_SERVICE_UNAVAILABLE, "Chưa kiểm được danh mục ứng dụng");
    }
}
