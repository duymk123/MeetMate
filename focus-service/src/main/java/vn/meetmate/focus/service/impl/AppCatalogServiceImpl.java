package vn.meetmate.focus.service.impl;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.meetmate.focus.common.ErrorCode;
import vn.meetmate.focus.dto.response.AppCatalog;
import vn.meetmate.focus.dto.response.CatalogCheckResult;
import vn.meetmate.focus.exception.BusinessException;
import vn.meetmate.focus.repository.AppCatalogQueries;
import vn.meetmate.focus.service.AppCatalogService;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Service
public class AppCatalogServiceImpl implements AppCatalogService {
    private final AppCatalogQueries queries;

    public AppCatalogServiceImpl(AppCatalogQueries queries) {
        this.queries = queries;
    }

    /** Phiên bản và các mục đọc trong cùng một transaction để khớp nhau. */
    @Override
    @Transactional(readOnly = true)
    public AppCatalog catalog() {
        int version = queries.catalogVersion()
                .orElseThrow(() -> new IllegalStateException("focus_settings has no global row"));
        return new AppCatalog(version, queries.activeItems());
    }

    @Override
    @Transactional(readOnly = true)
    public CatalogCheckResult check(List<String> keys) {
        if (keys.size() > MAX_CHECK_KEYS) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "keys: at most " + MAX_CHECK_KEYS + " items");
        }
        // Khóa gửi lặp chỉ trả một lần, giữ thứ tự gửi.
        Set<String> requested = new LinkedHashSet<>(keys);
        Set<String> active = requested.isEmpty() ? Set.of() : queries.activeKeys(requested);
        List<String> found = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        for (String key : requested) {
            // So khớp đúng chữ hoa thường trong Java: collation của MySQL không phân biệt hoa thường.
            (active.contains(key) ? found : missing).add(key);
        }
        return new CatalogCheckResult(found, missing);
    }
}
