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

import java.time.Instant;
import java.util.UUID;

/**
 * Gọi GET /internal/meetings/{meetingId} của meeting-service. 404 thành NOT_FOUND; lỗi khác thành SERVICE_UNAVAILABLE
 * vì OpenAPI task-service chỉ có mã riêng cho team-service.
 */
@Component
public class MeetingClient {
    private static final Logger log = LoggerFactory.getLogger(MeetingClient.class);

    private final RestClient client;

    public MeetingClient(@Qualifier("meetingServiceClient") RestClient client) {
        this.client = client;
    }

    public InternalMeeting getMeeting(UUID meetingId) {
        InternalMeeting meeting;
        try {
            meeting = client.get().uri("/internal/meetings/{meetingId}", meetingId)
                    .retrieve().body(InternalMeeting.class);
        } catch (RestClientResponseException error) {
            if (error.getStatusCode().value() == HttpStatus.NOT_FOUND.value()) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Meeting not found");
            }
            log.warn("meeting-service returned {}", error.getStatusCode().value());
            throw unavailable();
        } catch (RestClientException | IllegalStateException error) {
            log.warn("meeting-service unavailable: {}", error.getClass().getSimpleName());
            throw unavailable();
        }
        if (meeting == null || !meetingId.equals(meeting.meetingId()) || meeting.teamId() == null
                || meeting.hostId() == null || meeting.title() == null) {
            log.error("Invalid meeting response from meeting-service for meeting {}", meetingId);
            throw unavailable();
        }
        return meeting;
    }

    private static BusinessException unavailable() {
        return new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "Meeting service unavailable");
    }

    /** Phần của InternalMeeting task-service dùng. startedAt null khi cuộc họp chưa bắt đầu. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record InternalMeeting(UUID meetingId, UUID teamId, String title, String status, UUID hostId,
                                  Instant startedAt) {
    }
}
