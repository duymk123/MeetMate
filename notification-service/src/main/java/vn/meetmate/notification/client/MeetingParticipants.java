package vn.meetmate.notification.client;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import vn.meetmate.notification.common.ErrorCode;
import vn.meetmate.notification.exception.BusinessException;

import java.util.Optional;
import java.util.UUID;

/** Quyền của một người trong cuộc họp: meeting-service GET /internal/meetings/{meetingId}/participants/{userId}. */
@Component
public class MeetingParticipants {
    /** InternalParticipant (meeting-service-openapi.yaml), chỉ các trường hub cần. */
    public record Participant(UUID meetingId, UUID userId, String role, String status) {
        public boolean removed() {
            return "REMOVED".equals(status);
        }

        public boolean host() {
            return "HOST".equals(role);
        }
    }

    private final RestClient meeting;

    public MeetingParticipants(@Qualifier("meetingServiceClient") RestClient meeting) {
        this.meeting = meeting;
    }

    /**
     * @return rỗng khi người này không được mời hoặc cuộc họp không tồn tại (404)
     * @throws BusinessException SERVICE_UNAVAILABLE khi meeting-service không trả lời đúng
     */
    public Optional<Participant> find(UUID meetingId, UUID userId) {
        try {
            Participant participant = meeting.get()
                    .uri("/internal/meetings/{meetingId}/participants/{userId}", meetingId, userId)
                    .retrieve().body(Participant.class);
            if (participant == null) throw unavailable();
            return Optional.of(participant);
        } catch (HttpClientErrorException.NotFound missing) {
            return Optional.empty();
        } catch (RestClientException error) {
            throw unavailable();
        }
    }

    private static BusinessException unavailable() {
        return new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "Chưa kiểm được quyền vào cuộc họp");
    }
}
