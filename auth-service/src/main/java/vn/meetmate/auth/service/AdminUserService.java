package vn.meetmate.auth.service;

import org.springframework.data.domain.Page;
import vn.meetmate.auth.common.Actor;
import vn.meetmate.auth.common.StatsPeriod;
import vn.meetmate.auth.dto.response.AdminUser;
import vn.meetmate.auth.dto.response.AdminUserDetail;
import vn.meetmate.auth.dto.response.UserStats;

import java.util.List;
import java.util.UUID;

/** Quản lý người dùng cho admin (UC-ADM-01) và thống kê người dùng (UC-ADM-05). Quyền ADMIN kiểm ở SecurityConfig. */
public interface AdminUserService {

    /**
     * @param sort dạng field,asc|desc; field là createdAt, fullName, email
     * @throws vn.meetmate.auth.exception.BusinessException VALIDATION_ERROR (tham số sai),
     *         IDENTITY_PROVIDER_UNAVAILABLE (không đọc được role)
     */
    Page<AdminUser> list(String q, String status, int page, int size, List<String> sort);

    /** @throws vn.meetmate.auth.exception.BusinessException NOT_FOUND, IDENTITY_PROVIDER_UNAVAILABLE */
    AdminUserDetail detail(UUID userId);

    /**
     * Tắt tài khoản ở Keycloak, thu hồi mọi phiên, rồi lưu trạng thái và nhật ký. Người đã bị khóa thì vẫn tắt lại ở
     * Keycloak nhưng không ghi nhật ký mới.
     * @throws vn.meetmate.auth.exception.BusinessException CANNOT_DISABLE_SELF, NOT_FOUND, IDENTITY_PROVIDER_UNAVAILABLE
     */
    AdminUser disable(Actor admin, UUID userId, String reason);

    /** @throws vn.meetmate.auth.exception.BusinessException NOT_FOUND, IDENTITY_PROVIDER_UNAVAILABLE */
    AdminUser enable(Actor admin, UUID userId);

    UserStats stats(StatsPeriod period);
}
