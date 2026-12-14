package vn.meetmate.team.client;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import vn.meetmate.team.common.ErrorCode;
import vn.meetmate.team.exception.BusinessException;
import java.util.*;

@Component
public class MemberDirectory {
    public record Profile(UUID userId, String email, String displayName, String fullName, String avatarUrl) {
        public Profile(UUID userId, String email, String displayName) {
            this(userId, email, displayName, null, null);
        }
    }

    private final RestClient auth;
    public MemberDirectory(@Qualifier("authServiceClient") RestClient auth) { this.auth = auth; }

    public Map<UUID, Profile> profiles(Set<UUID> ids) {
        try {
            Profile[] rows = auth.post().uri("/internal/users/batch").body(Map.of("userIds", ids))
                    .retrieve().body(Profile[].class);
            Map<UUID, Profile> result = new HashMap<>();
            if (rows != null) {
                for (Profile row : rows) {
                    if (row != null && ids.contains(row.userId()) && row.email() != null && row.displayName() != null) {
                        result.put(row.userId(), row);
                    }
                }
            }
            if (!result.keySet().equals(ids)) throw unavailable();
            return result;
        } catch (RestClientException error) {
            throw unavailable();
        }
    }

    private static BusinessException unavailable() {
        return new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "Chưa tra được hồ sơ thành viên");
    }
}
