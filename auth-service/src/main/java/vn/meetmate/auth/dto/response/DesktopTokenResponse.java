package vn.meetmate.auth.dto.response;

import vn.meetmate.auth.client.KeycloakClient.TokenSet;

/**
 * DesktopTokenResponse (C08): refresh token trả trong body, main process của desktop mã hóa bằng safeStorage.
 * expiresIn, refreshExpiresIn tính bằng giây.
 */
public record DesktopTokenResponse(String accessToken, long expiresIn, String refreshToken, long refreshExpiresIn,
                                   String tokenType) {

    public static DesktopTokenResponse of(TokenSet tokens) {
        return new DesktopTokenResponse(tokens.accessToken(), tokens.expiresIn(), tokens.refreshToken(),
                tokens.refreshExpiresIn(), "Bearer");
    }

    @Override
    public String toString() {
        return "DesktopTokenResponse[expiresIn=" + expiresIn + "]";
    }
}
