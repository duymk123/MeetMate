package vn.meetmate.auth.service.impl;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.meetmate.auth.client.AvatarStorage;
import vn.meetmate.auth.client.GrantRejectedException;
import vn.meetmate.auth.client.KeycloakClient;
import vn.meetmate.auth.common.Actor;
import vn.meetmate.auth.common.ErrorCode;
import vn.meetmate.auth.dto.request.ChangePasswordRequest;
import vn.meetmate.auth.dto.request.UpdateProfileRequest;
import vn.meetmate.auth.dto.response.UserProfile;
import vn.meetmate.auth.exception.BusinessException;
import vn.meetmate.auth.repository.UserProfileQueries;
import vn.meetmate.auth.repository.UserProfileQueries.Profile;
import vn.meetmate.auth.service.Passwords;
import vn.meetmate.auth.service.ProfileService;

import java.time.Clock;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

@Service
public class ProfileServiceImpl implements ProfileService {
    /** UC-AUTH-05: ảnh đại diện tối đa 2 MB. */
    static final int AVATAR_MAX_BYTES = 2 * 1024 * 1024;
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};

    private final UserProfileQueries profiles;
    private final AvatarStorage avatars;
    private final KeycloakClient keycloak;
    private final TransactionTemplate tx;
    private final Clock clock;

    public ProfileServiceImpl(UserProfileQueries profiles, AvatarStorage avatars, KeycloakClient keycloak,
                              PlatformTransactionManager manager, Clock clock) {
        this.profiles = profiles;
        this.avatars = avatars;
        this.keycloak = keycloak;
        this.tx = new TransactionTemplate(manager);
        this.clock = clock;
    }

    @Override
    public UserProfile me(Actor actor) {
        return view(load(actor.userId()), actor);
    }

    /**
     * UC-AUTH-05 bước 3. Sai version thì CONCURRENT_UPDATE (E2). Tên hiển thị mới chỉ dùng cho cuộc họp tạo sau
     * (BR-AUTH-07): meeting-service chụp tên lúc mời, không cần báo sang.
     */
    @Override
    public UserProfile update(Actor actor, UpdateProfileRequest request) {
        if (profiles.update(actor.userId(), request.fullName(), request.displayName(), request.version(),
                clock.instant()) == 0) {
            load(actor.userId());
            throw new BusinessException(ErrorCode.CONCURRENT_UPDATE, "Profile was changed, reload and retry");
        }
        return me(actor);
    }

    /**
     * UC-AUTH-05 bước 2, 3 với ảnh đại diện. Kiểm định dạng bằng chữ ký đầu file, không tin Content-Type. Tải ảnh lên
     * trước, ghi key mới, rồi mới xóa ảnh cũ; ghi DB lỗi thì xóa ảnh vừa tải.
     */
    @Override
    public UserProfile changeAvatar(Actor actor, byte[] content) {
        String extension = startsWith(content, PNG) ? "png" : startsWith(content, JPEG) ? "jpg" : null;
        if (extension == null || content.length > AVATAR_MAX_BYTES) {
            throw new BusinessException(ErrorCode.INVALID_AVATAR, "Avatar must be a PNG or JPEG image up to 2 MB");
        }
        String key = "users/" + actor.userId() + "/" + UUID.randomUUID() + "." + extension;
        avatars.put(key, content, extension.equals("png") ? "image/png" : "image/jpeg");
        String previous;
        try {
            previous = tx.execute(status -> {
                Profile current = profiles.findByIdForUpdate(actor.userId()).orElseThrow(ProfileServiceImpl::notFound);
                profiles.setAvatar(actor.userId(), key, clock.instant());
                return current.avatarObjectKey();
            });
        } catch (RuntimeException failed) {
            avatars.deleteQuietly(key);
            throw failed;
        }
        if (previous != null) {
            avatars.deleteQuietly(previous);
        }
        return me(actor);
    }

    /**
     * UC-AUTH-05 A1. Xác minh mật khẩu hiện tại bằng password grant (sai thì INVALID_CREDENTIALS, E3) rồi kết thúc
     * ngay phiên vừa mở để kiểm. Thu hồi các phiên khác trước khi đặt mật khẩu mới: đặt lỗi thì người dùng thử lại
     * được với mật khẩu cũ; làm ngược lại thì lần thử lại sẽ sai mật khẩu hiện tại.
     */
    @Override
    public void changePassword(Actor actor, ChangePasswordRequest request) {
        Profile profile = load(actor.userId());
        if (!Passwords.acceptable(request.newPassword(), profile.email())) {
            throw new BusinessException(ErrorCode.WEAK_PASSWORD, "Password does not meet the policy");
        }
        KeycloakClient.TokenSet check;
        try {
            check = keycloak.passwordGrant(profile.email(), request.currentPassword());
        } catch (GrantRejectedException rejected) {
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS, "Current password is wrong");
        }
        keycloak.logoutQuietly(check.refreshToken());
        keycloak.logoutOtherSessions(actor.userId(), actor.sessionId());
        keycloak.resetPassword(actor.userId(), request.newPassword());
    }

    private Profile load(UUID userId) {
        return profiles.findById(userId).orElseThrow(ProfileServiceImpl::notFound);
    }

    /** roles lấy theo JWT đã xác minh: Keycloak giữ role, user_profiles không có cột role. */
    private UserProfile view(Profile profile, Actor actor) {
        String avatarUrl = profile.avatarObjectKey() == null ? null : avatars.url(profile.avatarObjectKey());
        return new UserProfile(profile.id(), profile.email(), profile.fullName(), profile.displayName(), avatarUrl,
                List.of(actor.role().name()), profile.createdAt(), profile.version());
    }

    private static boolean startsWith(byte[] content, byte[] signature) {
        return content.length >= signature.length
                && Arrays.equals(content, 0, signature.length, signature, 0, signature.length);
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorCode.NOT_FOUND, "Profile not found");
    }
}
