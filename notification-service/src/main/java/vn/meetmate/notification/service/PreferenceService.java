package vn.meetmate.notification.service;

import vn.meetmate.notification.dto.response.Preferences;

import java.util.UUID;

/** Kênh nhận thông báo theo loại (UC-NOTI-03, SCR-18 tab Cài đặt). Thông báo trong app luôn bật. */
public interface PreferenceService {

    /** Đủ mọi loại; loại chưa lưu lấy mặc định ở bảng loại thông báo của 08-notification.md. */
    Preferences get(UUID userId);

    /**
     * Lưu các loại có trong request, loại khác giữ nguyên. Giá trị bằng mặc định thì xóa dòng đã lưu.
     * @throws vn.meetmate.notification.exception.BusinessException VALIDATION_ERROR khi một loại xuất hiện hai lần
     *         hoặc tắt email TEAM_INVITED
     */
    Preferences update(UUID userId, Preferences request);
}
