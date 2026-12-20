package vn.meetmate.task.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Tên hiển thị cho PersonRef, lấy qua POST /internal/users/batch của auth-service (database/task README, mục
 * "Ánh xạ"). Tên chỉ để hiển thị nên auth-service lỗi thì trả map thiếu tên, không làm hỏng thao tác.
 */
@Component
public class UserDirectory {
    private static final Logger log = LoggerFactory.getLogger(UserDirectory.class);
    /** maxItems của userIds trong OpenAPI auth-service. */
    private static final int BATCH_LIMIT = 200;

    private final RestClient client;

    public UserDirectory(@Qualifier("authServiceClient") RestClient client) {
        this.client = client;
    }

    /** Map userId sang tên hiển thị và avatar; người không tìm thấy thì vắng mặt. */
    public Map<UUID, Profile> profiles(Collection<UUID> userIds) {
        List<UUID> ids = userIds.stream().filter(Objects::nonNull).distinct().toList();
        Map<UUID, Profile> result = new HashMap<>();
        for (int from = 0; from < ids.size(); from += BATCH_LIMIT) {
            List<UUID> chunk = ids.subList(from, Math.min(ids.size(), from + BATCH_LIMIT));
            try {
                Profile[] found = client.post().uri("/internal/users/batch")
                        .body(Map.of("userIds", chunk)).retrieve().body(Profile[].class);
                if (found != null) {
                    for (Profile profile : found) {
                        if (profile != null && profile.userId() != null) {
                            result.put(profile.userId(), profile);
                        }
                    }
                }
            } catch (RestClientException | IllegalStateException error) {
                log.warn("auth-service unavailable for user names: {}", error.getClass().getSimpleName());
                return result;
            }
        }
        return result;
    }

    /** UserSummary rút gọn. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Profile(UUID userId, String displayName, String avatarUrl) {
    }
}
