package vn.meetmate.meeting.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import vn.meetmate.meeting.common.ErrorCode;
import vn.meetmate.meeting.common.ProcessingStatus;
import vn.meetmate.meeting.exception.BusinessException;

import java.time.Instant;
import java.util.UUID;

/**
 * Gọi REST nội bộ của ai-service (docs/api/ai-service-openapi.yaml, tag Internal). 409 thành PROCESSING_IN_PROGRESS,
 * 410 thành TRANSCRIPT_EXPIRED; mọi lỗi khác (404, 401, 403, 5xx, timeout, kết nối) thành AI_SERVICE_UNAVAILABLE
 * để UC-SUM-04 không tính lần đó vào V11.
 */
@Component
public class AiClient {
    private static final Logger log = LoggerFactory.getLogger(AiClient.class);

    private final RestClient client;

    public AiClient(@Qualifier("aiServiceClient") RestClient client) {
        this.client = client;
    }

    /** POST /internal/meetings/{meetingId}/reprocess (UC-SUM-04 bước 2). ai-service đưa job về PENDING. */
    public ProcessingJob reprocess(UUID meetingId, UUID requestedBy, boolean reextractTasks) {
        ProcessingJob job;
        try {
            job = client.post().uri("/internal/meetings/{meetingId}/reprocess", meetingId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new ReprocessRequest(requestedBy, reextractTasks))
                    .retrieve().body(ProcessingJob.class);
        } catch (RestClientResponseException error) {
            int status = error.getStatusCode().value();
            if (status == 409) {
                throw new BusinessException(ErrorCode.PROCESSING_IN_PROGRESS, "AI processing is in progress");
            }
            if (status == 410) {
                throw new BusinessException(ErrorCode.TRANSCRIPT_EXPIRED, "Transcript has expired");
            }
            log.warn("ai-service reprocess returned {}", status);
            throw unavailable();
        } catch (RestClientException | IllegalStateException error) {
            log.warn("ai-service unavailable: {}", error.getClass().getSimpleName());
            throw unavailable();
        }
        if (job == null || job.status() == null || job.updatedAt() == null || !meetingId.equals(job.meetingId())) {
            log.error("Invalid reprocess response from ai-service for meeting {}", meetingId);
            throw unavailable();
        }
        return job;
    }

    private static BusinessException unavailable() {
        return new BusinessException(ErrorCode.AI_SERVICE_UNAVAILABLE, "AI service unavailable");
    }

    record ReprocessRequest(UUID requestedBy, boolean reextractTasks) {}

    /** ProcessingJob của ai-service; JobStatus là ProcessingStatus trừ NOT_STARTED. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ProcessingJob(UUID meetingId, ProcessingStatus status, Integer reprocessCount, Instant updatedAt) {}
}
