package vn.meetmate.notification.controller;

import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.meetmate.notification.common.Actor;
import vn.meetmate.notification.dto.response.Preferences;
import vn.meetmate.notification.service.PreferenceService;

/** Cấu hình kênh nhận thông báo (UC-NOTI-03, SCR-18 tab Cài đặt). Danh tính lấy từ JWT (P4). */
@RestController
@RequestMapping("/api/v1/notifications/preferences")
public class PreferenceController {
    private final PreferenceService preferences;

    public PreferenceController(PreferenceService preferences) {
        this.preferences = preferences;
    }

    /** GET /api/v1/notifications/preferences. Mục đích: bảng email, thông báo Windows theo từng loại. */
    @GetMapping
    public Preferences get(@AuthenticationPrincipal Actor actor) {
        return preferences.get(actor.userId());
    }

    /**
     * PUT /api/v1/notifications/preferences. Mục đích: lưu tùy chọn; chỉ loại có trong items bị đổi.
     * Lỗi: 400 VALIDATION_ERROR (thiếu trường, loại lạ, loại trùng, tắt email TEAM_INVITED).
     */
    @PutMapping
    public Preferences update(@AuthenticationPrincipal Actor actor, @Valid @RequestBody Preferences request) {
        return preferences.update(actor.userId(), request);
    }
}
