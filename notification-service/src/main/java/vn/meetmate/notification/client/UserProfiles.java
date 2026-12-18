package vn.meetmate.notification.client;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import vn.meetmate.notification.common.ErrorCode;
import vn.meetmate.notification.exception.BusinessException;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Hồ sơ rút gọn từ auth-service: POST /internal/users/batch, dùng khi user_directory chưa có người nhận. */
@Component
public class UserProfiles {
    public record Profile(UUID userId, String email, String displayName) {}

    private final RestClient auth;

    public UserProfiles(@Qualifier("authServiceClient") RestClient auth) {
        this.auth = auth;
    }

    /**
     * @return hồ sơ của người dùng, rỗng nếu auth-service không có id này
     * @throws BusinessException SERVICE_UNAVAILABLE khi auth-service không trả lời; consumer retry rồi vào DLQ
     */
    public Optional<Profile> find(UUID userId) {
        try {
            Profile[] rows = auth.post().uri("/internal/users/batch").body(Map.of("userIds", List.of(userId)))
                    .retrieve().body(Profile[].class);
            if (rows == null) throw unavailable();
            return Arrays.stream(rows)
                    .filter(row -> row != null && userId.equals(row.userId()) && row.email() != null
                            && row.displayName() != null)
                    .findFirst();
        } catch (RestClientException error) {
            throw unavailable();
        }
    }

    private static BusinessException unavailable() {
        return new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "Chưa tra được hồ sơ người nhận");
    }
}
