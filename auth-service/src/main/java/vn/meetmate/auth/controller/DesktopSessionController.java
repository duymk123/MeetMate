package vn.meetmate.auth.controller;

import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.meetmate.auth.dto.request.LoginRequest;
import vn.meetmate.auth.dto.request.RefreshTokenRequest;
import vn.meetmate.auth.dto.response.DesktopTokenResponse;
import vn.meetmate.auth.service.SessionService;

/** Nhóm endpoint phiên đăng nhập cho desktop (C08): trả và nhận refresh token trong body. Không cần JWT. */
@RestController
@RequestMapping("/api/v1/auth/desktop")
public class DesktopSessionController {
    private final SessionService sessions;

    public DesktopSessionController(SessionService sessions) {
        this.sessions = sessions;
    }

    /** POST /api/v1/auth/desktop/login. Mục đích: đăng nhập bằng email, mật khẩu (UC-AUTH-02). */
    @PostMapping("/login")
    public ResponseEntity<DesktopTokenResponse> login(@Valid @RequestBody LoginRequest request) {
        return tokens(sessions.login(request));
    }

    /** POST /api/v1/auth/desktop/refresh. Mục đích: làm mới access token, xoay vòng refresh token (BR-AUTH-06). */
    @PostMapping("/refresh")
    public ResponseEntity<DesktopTokenResponse> refresh(@Valid @RequestBody RefreshTokenRequest request) {
        return tokens(sessions.refresh(request.refreshToken()));
    }

    /** POST /api/v1/auth/desktop/logout. Mục đích: kết thúc phiên Keycloak (UC-AUTH-03). Trả 204 cả khi token đã hết hạn. */
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@Valid @RequestBody RefreshTokenRequest request) {
        sessions.logout(request.refreshToken());
        return ResponseEntity.noContent().build();
    }

    /** Response có token không được lưu ở cache nào. */
    private static ResponseEntity<DesktopTokenResponse> tokens(DesktopTokenResponse body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
