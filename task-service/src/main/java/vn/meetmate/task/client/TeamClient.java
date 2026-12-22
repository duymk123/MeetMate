package vn.meetmate.task.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import vn.meetmate.task.common.ErrorCode;
import vn.meetmate.task.exception.BusinessException;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Gọi /internal/** của team-service (docs/api/README.md, mục "REST nội bộ"). Lỗi mạng, timeout, 5xx thành
 * TEAM_SERVICE_UNAVAILABLE; consumer để lỗi này đi retry rồi vào DLQ (UC-TASK-01 E2).
 */
@Component
public class TeamClient {
    private static final Logger log = LoggerFactory.getLogger(TeamClient.class);

    private final RestClient client;

    public TeamClient(@Qualifier("teamServiceClient") RestClient client) {
        this.client = client;
    }

    /**
     * GET /internal/teams/{teamId}/members/{userId}. Rỗng khi team-service trả 404: người đó không là thành viên
     * hoặc nhóm không tồn tại.
     */
    public Optional<InternalMember> findMember(UUID teamId, UUID userId) {
        try {
            InternalMember member = call(() -> client.get()
                    .uri("/internal/teams/{teamId}/members/{userId}", teamId, userId)
                    .retrieve().body(InternalMember.class));
            if (member == null || !userId.equals(member.userId())) {
                log.error("Invalid member response from team-service for team {}", teamId);
                throw unavailable();
            }
            return Optional.of(member);
        } catch (NotFound notFound) {
            return Optional.empty();
        }
    }

    /** GET /internal/teams/{teamId}/meeting-defaults: tên nhóm để chụp vào việc. */
    public String teamName(UUID teamId) {
        return defaults(teamId, TeamDefaults::teamName);
    }

    /** GET /internal/teams/{teamId}/meeting-defaults: múi giờ nhóm cho task.due-soon, task.overdue (UC-TASK-07). */
    public String timezone(UUID teamId) {
        return defaults(teamId, TeamDefaults::timezone);
    }

    private String defaults(UUID teamId, Function<TeamDefaults, String> field) {
        try {
            TeamDefaults defaults = call(() -> client.get()
                    .uri("/internal/teams/{teamId}/meeting-defaults", teamId)
                    .retrieve().body(TeamDefaults.class));
            String value = defaults == null ? null : field.apply(defaults);
            if (value == null || value.isBlank()) {
                log.error("Invalid meeting-defaults response from team-service for team {}", teamId);
                throw unavailable();
            }
            return value;
        } catch (NotFound notFound) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Team not found");
        }
    }

    private static <T> T call(Supplier<T> request) {
        try {
            return request.get();
        } catch (RestClientResponseException error) {
            if (error.getStatusCode().value() == HttpStatus.NOT_FOUND.value()) {
                throw new NotFound();
            }
            // 401 sau khi đã lấy token mới, 403 (client chưa có trong x-allowed-callers) là lỗi cấu hình: ghi log.
            log.warn("team-service returned {}", error.getStatusCode().value());
            throw unavailable();
        } catch (RestClientException | IllegalStateException error) {
            log.warn("team-service unavailable: {}", error.getClass().getSimpleName());
            throw unavailable();
        }
    }

    private static BusinessException unavailable() {
        return new BusinessException(ErrorCode.TEAM_SERVICE_UNAVAILABLE, "Team service unavailable");
    }

    /** Đánh dấu 404 trong lớp này, không ra ngoài. */
    private static final class NotFound extends RuntimeException {
        NotFound() {
            super(null, null, false, false);
        }
    }

    /** InternalMember. role là OWNER, DEPUTY, SECRETARY hoặc MEMBER. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record InternalMember(UUID teamId, UUID userId, String role, String displayName) {
        /** Trưởng nhóm, phó nhóm, thư ký quản lý mọi việc của nhóm (BR-TASK-02 đến 05). */
        public boolean managesTasks() {
            return "OWNER".equals(role) || "DEPUTY".equals(role) || "SECRETARY".equals(role);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record TeamDefaults(UUID teamId, String teamName, String timezone) {
    }
}
