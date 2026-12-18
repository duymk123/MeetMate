package vn.meetmate.auth.service;

import vn.meetmate.auth.dto.request.LoginRequest;
import vn.meetmate.auth.dto.response.DesktopTokenResponse;

/** Phiên đăng nhập của desktop qua Keycloak (UC-AUTH-02, UC-AUTH-03, C08). */
public interface SessionService {

    DesktopTokenResponse login(LoginRequest request);

    DesktopTokenResponse refresh(String refreshToken);

    void logout(String refreshToken);
}
