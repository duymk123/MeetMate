package vn.meetmate.focus.service.impl;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import vn.meetmate.focus.common.Actor;
import vn.meetmate.focus.common.AppCategory;
import vn.meetmate.focus.common.ErrorCode;
import vn.meetmate.focus.common.ErrorResponse.FieldError;
import vn.meetmate.focus.dto.request.CatalogItemRequest;
import vn.meetmate.focus.dto.response.CatalogItem;
import vn.meetmate.focus.entity.AdminAuditLog;
import vn.meetmate.focus.entity.AppCatalogItem;
import vn.meetmate.focus.exception.BusinessException;
import vn.meetmate.focus.repository.AppCatalogItemRepository;
import vn.meetmate.focus.repository.AppCatalogQueries;
import vn.meetmate.focus.service.AdminAppCatalogService;
import vn.meetmate.focus.service.AdminAuditWriter;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Mọi lần sửa lấy khóa danh mục trước (AppCatalogQueries.lockCatalog), rồi kiểm và ghi. Tên tiến trình và từ khóa so
 * như bộ phân loại trên desktop (app-classifier.ts): tên tiến trình bỏ khoảng trắng hai đầu, không phân biệt hoa
 * thường; từ khóa giữ nguyên khoảng trắng, so ở dạng NFC không phân biệt hoa thường.
 */
@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
public class AdminAppCatalogServiceImpl implements AdminAppCatalogService {
    private static final Pattern ITEM_KEY = Pattern.compile("[a-z0-9-]{2,50}");

    private final AppCatalogQueries queries;
    private final AppCatalogItemRepository items;
    private final AdminAuditWriter audit;

    public AdminAppCatalogServiceImpl(AppCatalogQueries queries, AppCatalogItemRepository items,
                                      AdminAuditWriter audit) {
        this.queries = queries;
        this.items = items;
        this.audit = audit;
    }

    /** Khóa của mục đã xóa thì dùng lại dòng cũ: bật lại và ghi đè nội dung. */
    @Override
    public CatalogItem create(Actor admin, CatalogItemRequest request) {
        List<FieldError> errors = new ArrayList<>();
        Identifiers ids = identifiers(request, errors);
        throwIfAny(errors);
        queries.lockCatalog();
        Optional<AppCatalogItem> existing = items.findById(request.itemKey());
        if (existing.filter(AppCatalogItem::isActive).isPresent()) {
            throw new BusinessException(ErrorCode.CATALOG_ITEM_EXISTS, "Catalog item already exists");
        }
        checkNotShared(request.itemKey(), ids, errors);
        throwIfAny(errors);
        AppCatalogItem item = existing.orElseGet(() -> {
            AppCatalogItem created = new AppCatalogItem();
            created.setItemKey(request.itemKey());
            return created;
        });
        apply(item, request, ids);
        item.setActive(true);
        item.setUpdatedBy(admin.userId());
        items.saveAndFlush(item);
        queries.bumpCatalogVersion();
        audit.write(admin.userId(), AdminAuditLog.CATALOG_ITEM_CREATED, item.getItemKey(), null, describe(item));
        return view(item);
    }

    @Override
    public CatalogItem update(Actor admin, String itemKey, CatalogItemRequest request) {
        List<FieldError> errors = new ArrayList<>();
        if (!itemKey.equals(request.itemKey())) {
            errors.add(new FieldError("itemKey", "KEY_MISMATCH", "must equal the itemKey in the path"));
        }
        if (request.version() == null) {
            errors.add(new FieldError("version", "NOT_NULL", "must not be null"));
        }
        Identifiers ids = identifiers(request, errors);
        throwIfAny(errors);
        queries.lockCatalog();
        AppCatalogItem item = activeItem(itemKey);
        if (!item.getVersion().equals(request.version())) {
            throw new BusinessException(ErrorCode.CONCURRENT_UPDATE, "Catalog item changed, reload and retry");
        }
        if (item.isSystem() && request.category() != AppCategory.MEETING) {
            errors.add(new FieldError("category", "SYSTEM_ITEM", "system items must stay MEETING"));
        }
        checkNotShared(itemKey, ids, errors);
        throwIfAny(errors);
        Map<String, Object> old = describe(item);
        apply(item, request, ids);
        Map<String, Object> changed = describe(item);
        Map<String, Object> before = new LinkedHashMap<>();
        Map<String, Object> after = new LinkedHashMap<>();
        changed.forEach((field, value) -> {
            if (!value.equals(old.get(field))) {
                before.put(field, old.get(field));
                after.put(field, value);
            }
        });
        if (after.isEmpty()) {
            // Không đổi gì: không tăng phiên bản danh mục, không ghi nhật ký.
            return view(item);
        }
        item.setUpdatedBy(admin.userId());
        items.saveAndFlush(item);
        queries.bumpCatalogVersion();
        audit.write(admin.userId(), AdminAuditLog.CATALOG_ITEM_UPDATED, itemKey, before, after);
        return view(item);
    }

    /** Ngoại lệ của nhóm trỏ tới mục này tự mất: team-service và desktop chỉ nhận mục còn active. */
    @Override
    public void delete(Actor admin, String itemKey) {
        queries.lockCatalog();
        AppCatalogItem item = activeItem(itemKey);
        if (item.isSystem()) {
            throw new BusinessException(ErrorCode.CATALOG_ITEM_PROTECTED, "System catalog items cannot be deleted");
        }
        Map<String, Object> before = describe(item);
        item.setActive(false);
        item.setUpdatedBy(admin.userId());
        items.saveAndFlush(item);
        queries.bumpCatalogVersion();
        audit.write(admin.userId(), AdminAuditLog.CATALOG_ITEM_DELETED, itemKey, before, null);
    }

    /**
     * Khóa sai dạng thì không có mục nào: collation của MySQL không phân biệt hoa thường, nên "YouTube" sẽ tìm ra
     * "youtube" nếu không chặn ở đây.
     */
    private AppCatalogItem activeItem(String itemKey) {
        return Optional.of(itemKey).filter(key -> ITEM_KEY.matcher(key).matches())
                .flatMap(items::findById)
                .filter(AppCatalogItem::isActive)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Catalog item not found"));
    }

    /** Tên tiến trình và từ khóa sau khi chuẩn hóa, bỏ bản lặp trong cùng mục; giữ vị trí trong body để báo lỗi. */
    private static Identifiers identifiers(CatalogItemRequest request, List<FieldError> errors) {
        List<Indexed> processes = distinct(request.processNames(), String::strip,
                AdminAppCatalogServiceImpl::processKey);
        List<Indexed> keywords = distinct(request.windowTitleKeywords(), Function.identity(),
                AdminAppCatalogServiceImpl::keywordKey);
        if (processes.isEmpty() && keywords.isEmpty()) {
            errors.add(new FieldError("processNames", "IDENTIFIER_REQUIRED",
                    "processNames or windowTitleKeywords must not be empty"));
        }
        return new Identifiers(processes, keywords);
    }

    private static List<Indexed> distinct(List<String> values, Function<String, String> clean,
                                          Function<String, String> key) {
        Set<String> seen = new HashSet<>();
        List<Indexed> result = new ArrayList<>();
        for (int index = 0; index < values.size(); index++) {
            String value = clean.apply(values.get(index));
            if (seen.add(key.apply(value))) {
                result.add(new Indexed(index, value));
            }
        }
        return result;
    }

    /** Một tên tiến trình hay từ khóa chỉ thuộc một mục, để kết quả phân loại không tùy thứ tự các mục. */
    private void checkNotShared(String itemKey, Identifiers ids, List<FieldError> errors) {
        for (AppCatalogItem other : items.findByActiveTrue()) {
            if (other.getItemKey().equals(itemKey)) {
                continue;
            }
            Set<String> processes = keys(other.getProcessNames(), AdminAppCatalogServiceImpl::processKey);
            Set<String> keywords = keys(other.getWindowTitleKeywords(), AdminAppCatalogServiceImpl::keywordKey);
            for (Indexed process : ids.processNames()) {
                if (processes.contains(processKey(process.value()))) {
                    errors.add(new FieldError("processNames[" + process.index() + "]", "DUPLICATE",
                            "already used by " + other.getItemKey()));
                }
            }
            for (Indexed keyword : ids.windowTitleKeywords()) {
                if (keywords.contains(keywordKey(keyword.value()))) {
                    errors.add(new FieldError("windowTitleKeywords[" + keyword.index() + "]", "DUPLICATE",
                            "already used by " + other.getItemKey()));
                }
            }
        }
    }

    private static Set<String> keys(List<String> values, Function<String, String> key) {
        Set<String> result = new HashSet<>();
        values.forEach(value -> result.add(key.apply(value)));
        return result;
    }

    private static String processKey(String value) {
        return value.strip().toLowerCase(Locale.ROOT);
    }

    private static String keywordKey(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
    }

    private static void apply(AppCatalogItem item, CatalogItemRequest request, Identifiers ids) {
        item.setDisplayName(request.displayName().strip());
        item.setCategory(request.category());
        item.setProcessNames(new ArrayList<>(ids.processNames().stream().map(Indexed::value).toList()));
        item.setWindowTitleKeywords(new ArrayList<>(ids.windowTitleKeywords().stream().map(Indexed::value).toList()));
    }

    private static Map<String, Object> describe(AppCatalogItem item) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("displayName", item.getDisplayName());
        fields.put("category", item.getCategory().name());
        fields.put("processNames", List.copyOf(item.getProcessNames()));
        fields.put("windowTitleKeywords", List.copyOf(item.getWindowTitleKeywords()));
        return fields;
    }

    private static CatalogItem view(AppCatalogItem item) {
        return new CatalogItem(item.getItemKey(), item.getDisplayName(), item.getCategory().name(),
                List.copyOf(item.getProcessNames()), List.copyOf(item.getWindowTitleKeywords()), item.isSystem(),
                item.getVersion());
    }

    private static void throwIfAny(List<FieldError> errors) {
        if (!errors.isEmpty()) {
            throw new BusinessException(errors);
        }
    }

    private record Indexed(int index, String value) {
    }

    private record Identifiers(List<Indexed> processNames, List<Indexed> windowTitleKeywords) {
    }
}
