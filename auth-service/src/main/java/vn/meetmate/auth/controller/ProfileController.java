package vn.meetmate.auth.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.meetmate.auth.common.Actor;
import vn.meetmate.auth.dto.response.UserProfile;
import vn.meetmate.auth.service.ProfileService;

/** Hồ sơ của tôi (SCR-04). Danh tính lấy từ JWT, không nhận userId từ client (P4). */
@RestController
@RequestMapping("/api/v1/me")
public class ProfileController {
    private final ProfileService profiles;

    public ProfileController(ProfileService profiles) {
        this.profiles = profiles;
    }

    /** GET /api/v1/me. Mục đích: hồ sơ sau khi đăng nhập (UC-AUTH-02 bước 6) và ở SCR-04 (UC-AUTH-05). */
    @GetMapping
    public UserProfile me(@AuthenticationPrincipal Actor actor) {
        return profiles.me(actor);
    }
}
