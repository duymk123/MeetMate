package vn.meetmate.auth.service;

import vn.meetmate.auth.dto.response.UserSummary;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** Hồ sơ rút gọn cho service khác (NEN-AUTH-01). */
public interface InternalUserService {

    /** @return hồ sơ của các id tìm thấy; id không tồn tại bị bỏ qua, không báo lỗi cả lô */
    List<UserSummary> summaries(Collection<UUID> userIds);
}
