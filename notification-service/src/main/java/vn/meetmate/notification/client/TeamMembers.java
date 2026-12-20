package vn.meetmate.notification.client;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import vn.meetmate.notification.common.ErrorCode;
import vn.meetmate.notification.exception.BusinessException;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Thành viên nhóm qua team-service GET /internal/teams/{teamId}/members (người nhận minutes.published). */
@Component
public class TeamMembers {
    /** InternalMember (team-service-openapi.yaml), chỉ các trường cần. */
    public record Member(UUID userId, String role, String displayName, String email) {}

    private final RestClient team;

    public TeamMembers(@Qualifier("teamServiceClient") RestClient team) {
        this.team = team;
    }

    /**
     * @return thành viên hiện tại; rỗng khi nhóm không còn (404)
     * @throws BusinessException SERVICE_UNAVAILABLE khi team-service không trả lời đúng; consumer retry rồi vào DLQ
     */
    public List<Member> list(UUID teamId) {
        try {
            Member[] rows = team.get().uri("/internal/teams/{teamId}/members", teamId).retrieve().body(Member[].class);
            if (rows == null) throw unavailable();
            return Arrays.stream(rows).filter(Objects::nonNull).filter(row -> row.userId() != null).toList();
        } catch (HttpClientErrorException.NotFound missing) {
            return List.of();
        } catch (RestClientException error) {
            throw unavailable();
        }
    }

    private static BusinessException unavailable() {
        return new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "Chưa lấy được thành viên nhóm");
    }
}
