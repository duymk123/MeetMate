package vn.meetmate.meeting.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import vn.meetmate.meeting.common.ErrorCode;
import vn.meetmate.meeting.common.FocusLevel;
import vn.meetmate.meeting.common.LlmMode;
import vn.meetmate.meeting.exception.BusinessException;

import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Gọi /internal/teams/** của team-service (docs/api/team-service-openapi.yaml, tag Internal). 404 của team-service
 * (nhóm không tồn tại) thành NOT_FOUND; timeout, 5xx, lỗi kết nối hay lỗi khác thành TEAM_SERVICE_UNAVAILABLE
 * (mục 7.3 COMMON-ARCHITECTURE). Không gọi khi đang giữ transaction.
 */
@Component
public class TeamClient {
    private static final Logger log = LoggerFactory.getLogger(TeamClient.class);
    private static final ParameterizedTypeReference<List<InternalMember>> MEMBER_LIST = new ParameterizedTypeReference<>() {
    };

    private final RestClient client;

    public TeamClient(@Qualifier("teamServiceClient") RestClient client) {
        this.client = client;
    }

    /** GET /internal/teams/{teamId}/members: mọi thành viên kèm tên hiển thị. */
    public List<InternalMember> listMembers(UUID teamId) {
        List<InternalMember> members = call(() -> client.get().uri("/internal/teams/{teamId}/members", teamId)
                .retrieve().body(MEMBER_LIST));
        return members == null ? List.of() : members;
    }

    /**
     * GET /internal/teams/{teamId}/members/{userId}: kiểm một người là thành viên nhóm. team-service trả 404
     * (NOT_A_TEAM_MEMBER hoặc nhóm không tồn tại) thành NOT_FOUND, để không lộ nhóm người gọi không thuộc về.
     */
    public InternalMember getMember(UUID teamId, UUID userId) {
        InternalMember member = call(() -> client.get().uri("/internal/teams/{teamId}/members/{userId}", teamId, userId)
                .retrieve().body(InternalMember.class));
        if (member == null || !userId.equals(member.userId())) {
            log.error("Invalid member response from team-service for team {}", teamId);
            throw unavailable();
        }
        return member;
    }

    /** GET /internal/teams/{teamId}/meeting-defaults: giá trị chụp vào cuộc họp lúc tạo (BR-MEET-03). */
    public MeetingDefaults meetingDefaults(UUID teamId) {
        MeetingDefaults defaults = call(() -> client.get().uri("/internal/teams/{teamId}/meeting-defaults", teamId)
                .retrieve().body(MeetingDefaults.class));
        if (defaults == null || defaults.focusPolicy() == null || defaults.focusPolicy().defaultLevel() == null
                || defaults.llmMode() == null
                || defaults.timezone() == null || defaults.teamName() == null
                || defaults.transcriptRetentionDays() == null) {
            log.error("Invalid meeting-defaults response from team-service for team {}", teamId);
            throw unavailable();
        }
        return defaults;
    }

    private static <T> T call(Supplier<T> request) {
        try {
            return request.get();
        } catch (RestClientResponseException error) {
            if (error.getStatusCode().value() == HttpStatus.NOT_FOUND.value()) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Team not found");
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

    /** InternalMember. role là OWNER, DEPUTY, SECRETARY hoặc MEMBER. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record InternalMember(UUID teamId, UUID userId, String role, String displayName, String email) {
    }

    /** MeetingDefaults. minutesRetentionDays null là không tự xóa (C13). */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MeetingDefaults(UUID teamId, String teamName, String timezone, LlmMode llmMode,
                                  Integer transcriptRetentionDays, Integer minutesRetentionDays,
                                  TeamFocusPolicy focusPolicy) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TeamFocusPolicy(boolean focusEnabledByDefault, boolean cameraAllowed, FocusLevel defaultLevel,
                                  List<String> appExceptions) {
    }
}
