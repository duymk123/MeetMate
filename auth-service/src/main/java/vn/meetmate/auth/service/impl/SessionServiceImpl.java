package vn.meetmate.auth.service.impl;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import vn.meetmate.auth.client.GrantRejectedException;
import vn.meetmate.auth.client.KeycloakClient;
import vn.meetmate.auth.client.KeycloakClient.BruteForceStatus;
import vn.meetmate.auth.common.ErrorCode;
import vn.meetmate.auth.dto.request.LoginRequest;
import vn.meetmate.auth.dto.response.DesktopTokenResponse;
import vn.meetmate.auth.exception.BusinessException;
import vn.meetmate.auth.repository.UserProfileQueries;
import vn.meetmate.auth.repository.UserProfileQueries.Profile;
import vn.meetmate.auth.service.Emails;
import vn.meetmate.auth.service.SessionService;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;

@Service
public class SessionServiceImpl implements SessionService {
    private final KeycloakClient keycloak;
    private final UserProfileQueries profiles;
    private final Clock clock;
    private final long lockSeconds;

    public SessionServiceImpl(KeycloakClient keycloak, UserProfileQueries profiles, Clock clock,
                              @Value("${meetmate.auth.login-lock-seconds}") long lockSeconds) {
        this.keycloak = keycloak;
        this.profiles = profiles;
        this.clock = clock;
        this.lockSeconds = lockSeconds;
    }

    /**
     * UC-AUTH-02 bước 3, 4. Keycloak trả cùng một lỗi invalid_grant cho sai mật khẩu, tài khoản bị khóa và khóa tạm,
     * nên khi bị từ chối mới tra hồ sơ và trạng thái brute force để chọn mã lỗi (E1, E2, E3).
     */
    @Override
    public DesktopTokenResponse login(LoginRequest request) {
        String email = Emails.normalize(request.email());
        KeycloakClient.TokenSet tokens;
        try {
            tokens = keycloak.passwordGrant(email, request.password());
        } catch (GrantRejectedException rejected) {
            throw loginRejected(email);
        }
        profiles.touchLastLogin(email, clock.instant());
        return DesktopTokenResponse.of(tokens);
    }

    private BusinessException loginRejected(String email) {
        Optional<Profile> profile = profiles.findByEmail(email);
        if (profile.isEmpty()) {
            return invalidCredentials();
        }
        if (profile.get().disabled()) {
            return new BusinessException(ErrorCode.ACCOUNT_DISABLED, "Account disabled");
        }
        BruteForceStatus status;
        try {
            status = keycloak.bruteForceStatus(profile.get().id());
        } catch (BusinessException unavailable) {
            // Mật khẩu đã bị từ chối; không đọc được trạng thái khóa thì vẫn báo sai thông tin đăng nhập.
            return invalidCredentials();
        }
        if (!status.disabled()) {
            return invalidCredentials();
        }
        Instant unlockAt = Instant.ofEpochMilli(status.lastFailure()).plusSeconds(lockSeconds);
        long retryAfter = Math.max(1, (unlockAt.toEpochMilli() - clock.millis() + 999) / 1000);
        return new BusinessException(ErrorCode.ACCOUNT_TEMPORARILY_LOCKED, "Account temporarily locked",
                Map.of("retryAfterSeconds", retryAfter));
    }

    /**
     * UC-AUTH-02 A1, A3. Keycloak từ chối refresh token (hết hạn, phiên đã kết thúc, hoặc token cũ bị dùng lại) thì
     * gọi logout với chính token đó để kết thúc phiên (BR-AUTH-06), rồi trả INVALID_REFRESH_TOKEN.
     */
    @Override
    public DesktopTokenResponse refresh(String refreshToken) {
        try {
            return DesktopTokenResponse.of(keycloak.refreshGrant(refreshToken));
        } catch (GrantRejectedException rejected) {
            keycloak.logoutQuietly(refreshToken);
            if (rejected.userDisabled()) {
                throw new BusinessException(ErrorCode.ACCOUNT_DISABLED, "Account disabled");
            }
            throw new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN, "Refresh token is no longer valid");
        }
    }

    /**
     * UC-AUTH-03 bước 3. Token đã hết hạn hoặc phiên đã kết thúc vẫn coi là đăng xuất xong; chỉ Keycloak không phản
     * hồi mới lỗi. Desktop đã xóa phiên trên máy trước khi gọi (E1).
     */
    @Override
    public void logout(String refreshToken) {
        keycloak.logout(refreshToken);
    }

    private static BusinessException invalidCredentials() {
        return new BusinessException(ErrorCode.INVALID_CREDENTIALS, "Invalid email or password");
    }
}
