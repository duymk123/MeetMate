package vn.meetmate.focus.controller;

import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.meetmate.focus.common.Actor;
import vn.meetmate.focus.dto.request.UpdateFocusSettingsRequest;
import vn.meetmate.focus.dto.response.FocusSettingsResponse;
import vn.meetmate.focus.service.AdminFocusSettingsService;

/** UC-ADM-03, UC-ADM-04: chỉ ADMIN (SecurityConfig). */
@RestController
@RequestMapping("/api/v1/admin/focus/settings")
public class AdminFocusSettingsController {
    private final AdminFocusSettingsService settings;

    public AdminFocusSettingsController(AdminFocusSettingsService settings) {
        this.settings = settings;
    }

    @GetMapping
    public FocusSettingsResponse get() {
        return settings.get();
    }

    @PutMapping
    public FocusSettingsResponse update(@AuthenticationPrincipal Actor admin,
                                        @Valid @RequestBody UpdateFocusSettingsRequest request) {
        return settings.update(admin, request);
    }
}
