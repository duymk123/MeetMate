package vn.meetmate.auth.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import vn.meetmate.auth.client.KeycloakClient;
import vn.meetmate.auth.common.Actor;
import vn.meetmate.auth.common.ErrorCode;
import vn.meetmate.auth.common.StatsPeriod;
import vn.meetmate.auth.dto.response.AdminUser;
import vn.meetmate.auth.dto.response.AdminUserDetail;
import vn.meetmate.auth.dto.response.UserStats;
import vn.meetmate.auth.exception.BusinessException;
import vn.meetmate.auth.repository.AdminAuditLogQueries;
import vn.meetmate.auth.repository.UserProfileQueries;
import vn.meetmate.auth.repository.UserProfileQueries.AdminRow;
import vn.meetmate.auth.service.AdminUserService;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * MINH-29, MINH-30. Keycloak giữ trạng thái enabled và role; user_profiles.status là bản sao để lọc (README DB auth).
 * Khóa, mở khóa: gọi Keycloak trước, ngoài transaction (mục 24.5 COMMON-ARCHITECTURE), thành công mới ghi
 * user_profiles và admin_audit_logs trong một transaction; ghi DB lỗi thì trả Keycloak về trạng thái cũ. Không log lý do
 * khóa hay email (P13).
 */
@Service
public class AdminUserServiceImpl implements AdminUserService {
    private static final Logger log = LoggerFactory.getLogger(AdminUserServiceImpl.class);
    /** OpenAPI parameters Size: 1 đến 100; q tối đa 100 ký tự. */
    static final int MAX_PAGE_SIZE = 100;
    static final int MAX_QUERY_LENGTH = 100;
    private static final Map<String, String> SORT_COLUMNS = Map.of(
            "createdAt", "created_at", "fullName", "full_name", "email", "email");

    private final UserProfileQueries profiles;
    private final AdminAuditLogQueries audit;
    private final KeycloakClient keycloak;
    private final ObjectMapper json;
    private final TransactionTemplate tx;
    private final Clock clock;

    public AdminUserServiceImpl(UserProfileQueries profiles, AdminAuditLogQueries audit, KeycloakClient keycloak,
                                ObjectMapper json, PlatformTransactionManager manager, Clock clock) {
        this.profiles = profiles;
        this.audit = audit;
        this.keycloak = keycloak;
        this.json = json;
        this.tx = new TransactionTemplate(manager);
        this.clock = clock;
    }

    @Override
    public Page<AdminUser> list(String q, String status, int page, int size, List<String> sort) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "page must be >= 0, size between 1 and 100");
        }
        String query = q == null || q.isBlank() ? null : q.strip();
        if (query != null && query.length() > MAX_QUERY_LENGTH) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "q: at most 100 characters");
        }
        if (status != null && !status.equals("ACTIVE") && !status.equals("DISABLED")) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "status: must be ACTIVE or DISABLED");
        }
        String orderBy = orderBy(sort);
        long total = profiles.count(query, status);
        long offset = (long) page * size;
        List<AdminRow> rows = offset >= total ? List.of() : profiles.search(query, status, orderBy, (int) offset, size);
        // Đọc role từ Keycloak sau khi đã có trang, không giữ transaction.
        List<AdminUser> content = new ArrayList<>(rows.size());
        for (AdminRow row : rows) {
            content.add(view(row, keycloak.realmRoles(row.id())));
        }
        return new PageImpl<>(content, PageRequest.of(page, size), total);
    }

    @Override
    public AdminUserDetail detail(UUID userId) {
        AdminRow row = load(userId);
        List<String> roles = keycloak.realmRoles(userId);
        return new AdminUserDetail(row.id(), row.email(), row.fullName(), row.displayName(), row.status(), roles,
                row.createdAt(), row.disabledAt(), row.disabledReason(), row.lastLoginAt(), row.disabledBy());
    }

    @Override
    public AdminUser disable(Actor admin, UUID userId, String reason) {
        if (admin.userId().equals(userId)) {
            throw new BusinessException(ErrorCode.CANNOT_DISABLE_SELF, "Admins cannot disable their own account");
        }
        AdminRow before = load(userId);
        String cleaned = reason.strip();
        keycloak.setEnabled(userId, false);
        keycloak.logoutAllSessions(userId);
        Instant now = clock.instant();
        try {
            tx.executeWithoutResult(status -> {
                // Cập nhật có điều kiện: hai admin cùng khóa chỉ ghi một dòng nhật ký.
                if (profiles.disable(userId, admin.userId(), cleaned, now) == 1) {
                    audit.insert(admin.userId(), AdminAuditLogQueries.USER_DISABLED, userId,
                            details(Map.of("reason", cleaned)), now);
                }
            });
        } catch (RuntimeException error) {
            if (!before.status().equals("DISABLED")) keycloak.setEnabledQuietly(userId, true);
            throw error;
        }
        log.info("Admin {} disabled user {}", admin.userId(), userId);
        return view(load(userId), keycloak.realmRoles(userId));
    }

    @Override
    public AdminUser enable(Actor admin, UUID userId) {
        AdminRow before = load(userId);
        keycloak.setEnabled(userId, true);
        Instant now = clock.instant();
        try {
            tx.executeWithoutResult(status -> {
                if (profiles.enable(userId, now) == 1) {
                    audit.insert(admin.userId(), AdminAuditLogQueries.USER_ENABLED, userId, null, now);
                }
            });
        } catch (RuntimeException error) {
            if (before.status().equals("DISABLED")) keycloak.setEnabledQuietly(userId, false);
            throw error;
        }
        log.info("Admin {} enabled user {}", admin.userId(), userId);
        return view(load(userId), keycloak.realmRoles(userId));
    }

    @Override
    @Transactional(readOnly = true)
    public UserStats stats(StatsPeriod period) {
        long[] counts = profiles.stats(period.since(clock.instant()));
        return new UserStats(period, counts[0], counts[1], counts[2]);
    }

    private AdminRow load(UUID userId) {
        return profiles.findAdminRow(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "User not found"));
    }

    private static AdminUser view(AdminRow row, List<String> roles) {
        return new AdminUser(row.id(), row.email(), row.fullName(), row.displayName(), row.status(), roles,
                row.createdAt(), row.disabledAt(), row.disabledReason());
    }

    /** Mặc định mới tạo trước; id làm khóa phụ để thứ tự ổn định giữa các trang. */
    static String orderBy(List<String> sort) {
        if (sort == null || sort.isEmpty()) return "created_at DESC, id";
        Set<String> used = new LinkedHashSet<>();
        List<String> clauses = new ArrayList<>();
        for (String item : sort) {
            String[] parts = item.split(",", -1);
            String column = SORT_COLUMNS.get(parts[0].strip());
            String direction = parts.length == 1 ? "asc" : parts[1].strip().toLowerCase(Locale.ROOT);
            if (column == null || parts.length > 2 || !(direction.equals("asc") || direction.equals("desc"))
                    || !used.add(column)) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                        "sort: field must be createdAt, fullName or email, direction asc or desc");
            }
            clauses.add(column + " " + direction.toUpperCase(Locale.ROOT));
        }
        clauses.add("id");
        return String.join(", ", clauses);
    }

    private String details(Map<String, Object> values) {
        try {
            return json.writeValueAsString(values);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Could not write audit details", error);
        }
    }
}
