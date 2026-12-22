package vn.meetmate.auth.controller;

import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.meetmate.auth.common.Actor;
import vn.meetmate.auth.common.StatsPeriod;
import vn.meetmate.auth.dto.request.DisableUserRequest;
import vn.meetmate.auth.dto.response.AdminUser;
import vn.meetmate.auth.dto.response.AdminUserDetail;
import vn.meetmate.auth.dto.response.UserStats;
import vn.meetmate.auth.service.AdminUserService;

import java.util.UUID;

/** API admin của auth-service (tag Admin trong auth-service-openapi.yaml). Quyền ADMIN kiểm ở SecurityConfig. */
@RestController
@RequestMapping("/api/v1/admin/users")
public class AdminUserController {
    private final AdminUserService users;

    public AdminUserController(AdminUserService users) {
        this.users = users;
    }

    /**
     * GET /api/v1/admin/users?q&status&page&size&sort. Mục đích: tab Người dùng SCR-19 (UC-ADM-01 bước 1).
     * Lỗi: 400 VALIDATION_ERROR, 403 FORBIDDEN, 503 IDENTITY_PROVIDER_UNAVAILABLE.
     */
    @GetMapping
    public Page<AdminUser> list(@RequestParam(required = false) String q,
                                @RequestParam(required = false) String status,
                                @RequestParam(defaultValue = "0") int page,
                                @RequestParam(defaultValue = "20") int size,
                                @RequestParam MultiValueMap<String, String> params) {
        // sort lặp được và mỗi giá trị có dấu phẩy (field,asc): đọc giá trị gốc, không để Spring tách theo dấu phẩy.
        return users.list(q, status, page, size, params.get("sort"));
    }

    /**
     * GET /api/v1/admin/users/stats?period=7d|30d|90d. Mục đích: ô người dùng của tab Thống kê SCR-19 (UC-ADM-05).
     * Chỉ số đếm. Lỗi: 400 VALIDATION_ERROR (period sai), 403 FORBIDDEN.
     */
    @GetMapping("/stats")
    public UserStats stats(@RequestParam(defaultValue = "30d") String period) {
        return users.stats(StatsPeriod.parse(period));
    }

    /** GET /api/v1/admin/users/{userId}. Mục đích: chi tiết người dùng (UC-ADM-01 A2). Lỗi: 404, 503. */
    @GetMapping("/{userId}")
    public AdminUserDetail detail(@PathVariable UUID userId) {
        return users.detail(userId);
    }

    /**
     * POST /api/v1/admin/users/{userId}/disable. Mục đích: khóa tài khoản, thu hồi mọi phiên (UC-ADM-01 bước 2 đến 4).
     * Lỗi: 400 VALIDATION_ERROR, 404 NOT_FOUND, 409 CANNOT_DISABLE_SELF, 503 IDENTITY_PROVIDER_UNAVAILABLE.
     */
    @PostMapping("/{userId}/disable")
    public AdminUser disable(@AuthenticationPrincipal Actor actor, @PathVariable UUID userId,
                             @Valid @RequestBody DisableUserRequest request) {
        return users.disable(actor, userId, request.reason());
    }

    /** POST /api/v1/admin/users/{userId}/enable. Mục đích: mở khóa (UC-ADM-01 A1). Lỗi: 404, 503. */
    @PostMapping("/{userId}/enable")
    public AdminUser enable(@AuthenticationPrincipal Actor actor, @PathVariable UUID userId) {
        return users.enable(actor, userId);
    }
}
