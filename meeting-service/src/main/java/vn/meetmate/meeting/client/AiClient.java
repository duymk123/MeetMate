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
 * Gọi REST nội bộ của ai-service (docs/api/ai-service-openapi.yaml, tag Internal). 409 phân biệt hết lượt và đang xử lý,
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
                try {
                    AiError body = error.getResponseBodyAs(AiError.class);
                    if (body != null && "REPROCESS_LIMIT_REACHED".equals(body.code())) {
                        throw new BusinessException(ErrorCode.REPROCESS_LIMIT_REACHED, "Minutes were regenerated 5 times");
                    }
                } catch (RestClientException | IllegalStateException ignored) {
                    // Bản cũ có thể chỉ trả HTTP 409 mà không có JSON.
                }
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

    /**
     * GET /internal/recordings/{recordingId}?userId= (UC-MEET-10 bước 5). ai-service trả 404 cả khi bản ghi thuộc
     * người khác, nên 404 thành RECORDING_NOT_READY (E4). Lỗi khác thành AI_SERVICE_UNAVAILABLE.
     */
    public Recording recording(UUID recordingId, UUID userId) {
        Recording recording;
        try {
            recording = client.get()
                    .uri(uri -> uri.path("/internal/recordings/{recordingId}").queryParam("userId", userId)
                            .build(recordingId))
                    .retrieve().body(Recording.class);
        } catch (RestClientResponseException error) {
            int status = error.getStatusCode().value();
            if (status == 404) {
                throw notReady();
            }
            log.warn("ai-service recording lookup returned {}", status);
            throw unavailable();
        } catch (RestClientException | IllegalStateException error) {
            log.warn("ai-service unavailable: {}", error.getClass().getSimpleName());
            throw unavailable();
        }
        if (recording == null || !recordingId.equals(recording.recordingId()) || recording.status() == null
                || recording.ownerId() == null || recording.teamId() == null || recording.durationSeconds() == null) {
            log.error("Invalid recording response from ai-service for recording {}", recordingId);
            throw unavailable();
        }
        return recording;
    }

    /** Chỉ đọc hạn lưu audio. Không cần quyền ADMIN hoặc các trường cấu hình model. */
    public int audioRetentionDays() {
        AudioRetention body;
        try {
            body = client.get().uri("/internal/audio-retention").retrieve().body(AudioRetention.class);
        } catch (RestClientException | IllegalStateException error) {
            throw unavailable();
        }
        if (body == null || body.audioRetentionDays() == null
                || body.audioRetentionDays() < 0 || body.audioRetentionDays() > 30) {
            throw unavailable();
        }
        return body.audioRetentionDays();
    }

    private record AudioRetention(Integer audioRetentionDays) {}

    public static BusinessException notReady() {
        return new BusinessException(ErrorCode.RECORDING_NOT_READY, "Recording is not ready for this user");
    }

    private static BusinessException unavailable() {
        return new BusinessException(ErrorCode.AI_SERVICE_UNAVAILABLE, "AI service unavailable");
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record AiError(String code) {}

    record ReprocessRequest(UUID requestedBy, boolean reextractTasks) {}

    /** ProcessingJob của ai-service; JobStatus là ProcessingStatus trừ NOT_STARTED. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ProcessingJob(UUID meetingId, ProcessingStatus status, Integer reprocessCount, Instant updatedAt) {}

    /** Recording của ai-service. USED là đã gắn với một cuộc họp, không dùng lại được. */
    public enum RecordingStatus {
        READY,
        USED
    }

    /** Recording (ai-service-openapi.yaml). durationSeconds tối đa 14400 (V08). */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Recording(UUID recordingId, UUID ownerId, UUID teamId, RecordingStatus status, Integer durationSeconds,
                            Long sizeBytes, String format, UUID meetingId) {}
}
