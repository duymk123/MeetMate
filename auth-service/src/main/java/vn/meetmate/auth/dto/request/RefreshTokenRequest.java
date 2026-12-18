package vn.meetmate.auth.dto.request;

import jakarta.validation.constraints.NotBlank;

/** RefreshTokenRequest: làm mới (UC-AUTH-02) và đăng xuất (UC-AUTH-03). Không log token (C08). */
public record RefreshTokenRequest(@NotBlank String refreshToken) {
    @Override
    public String toString() {
        return "RefreshTokenRequest[]";
    }
}
