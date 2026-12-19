package vn.meetmate.focus.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import vn.meetmate.focus.common.ErrorCode;
import vn.meetmate.focus.exception.BusinessException;

import java.util.UUID;

/**
 * Gọi /internal/meetings/** của meeting-service (docs/api/meeting-service-openapi.yaml, tag Internal). 404 (cuộc họp
 * không tồn tại hoặc người này không được mời) thành NOT_FOUND; timeout, 5xx, lỗi kết nối hay lỗi khác thành
 * MEETING_SERVICE_UNAVAILABLE (mục 7.3 COMMON-ARCHITECTURE). Không gọi khi đang giữ transaction.
 */
@Component
public class MeetingClient {
    private static final Logger log = LoggerFactory.getLogger(MeetingClient.class);

    private final RestClient client;

    public MeetingClient(@Qualifier("meetingServiceClient") RestClient client) {
        this.client = client;
    }

    /** GET /internal/meetings/{meetingId}/participants/{userId}: quyền hiện tại của một người trong cuộc họp. */
    public Participant getParticipant(UUID meetingId, UUID userId) {
        Participant participant;
        try {
            participant = client.get().uri("/internal/meetings/{meetingId}/participants/{userId}", meetingId, userId)
                    .retrieve().body(Participant.class);
        } catch (RestClientResponseException error) {
            if (error.getStatusCode().value() == HttpStatus.NOT_FOUND.value()) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Meeting not found");
            }
            // 401 sau khi đã lấy token mới, 403 (client chưa có trong x-allowed-callers) là lỗi cấu hình: ghi log.
            log.warn("meeting-service returned {}", error.getStatusCode().value());
            throw unavailable();
        } catch (RestClientException | IllegalStateException error) {
            log.warn("meeting-service unavailable: {}", error.getClass().getSimpleName());
            throw unavailable();
        }
        if (participant == null || !userId.equals(participant.userId()) || participant.displayName() == null
                || participant.status() == null || participant.meetingStatus() == null) {
            log.error("Invalid participant response from meeting-service for meeting {}", meetingId);
            throw unavailable();
        }
        return participant;
    }

    private static BusinessException unavailable() {
        return new BusinessException(ErrorCode.MEETING_SERVICE_UNAVAILABLE, "Meeting service unavailable");
    }

    /**
     * InternalParticipant, phần focus-service dùng.
     *
     * @param status        INVITED, JOINED, LEFT hoặc REMOVED
     * @param meetingStatus SCHEDULED, LIVE, PAUSED, ENDED hoặc CANCELLED
     * @param consentValid  đã đồng ý điều khoản hiện tại của cuộc họp
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Participant(UUID userId, String displayName, String status, String meetingStatus,
                              boolean consentValid) {
    }
}
