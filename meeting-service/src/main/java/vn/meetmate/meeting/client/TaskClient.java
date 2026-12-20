package vn.meetmate.meeting.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import vn.meetmate.meeting.common.ErrorCode;
import vn.meetmate.meeting.exception.BusinessException;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Gọi /internal/** của task-service (NEN-TASK-02). Mọi lỗi thành EXPORT_FAILED để desktop cho thử lại (UC-SUM-06). */
@Component
public class TaskClient {
    private static final Logger log = LoggerFactory.getLogger(TaskClient.class);
    private static final ParameterizedTypeReference<List<TaskSummary>> TASK_LIST = new ParameterizedTypeReference<>() {
    };

    private final RestClient client;

    public TaskClient(@Qualifier("taskServiceClient") RestClient client) {
        this.client = client;
    }

    /** GET /internal/tasks?meetingId=: việc OPEN, IN_PROGRESS, DONE của cuộc họp, lấy lúc xuất. */
    public List<TaskSummary> meetingTasks(UUID meetingId) {
        try {
            List<TaskSummary> tasks = client.get()
                    .uri(uri -> uri.path("/internal/tasks").queryParam("meetingId", meetingId).build())
                    .retrieve().body(TASK_LIST);
            return tasks == null ? List.of() : tasks;
        } catch (RestClientResponseException error) {
            log.warn("task-service returned {}", error.getStatusCode().value());
            throw failed();
        } catch (RestClientException | IllegalStateException error) {
            log.warn("task-service unavailable: {}", error.getClass().getSimpleName());
            throw failed();
        }
    }

    private static BusinessException failed() {
        return new BusinessException(ErrorCode.EXPORT_FAILED, "Cannot load tasks for export");
    }

    /** TaskSummary của task-service, chỉ các trường cần cho bảng công việc. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TaskSummary(UUID taskId, String title, String status, Assignee assignee, Instant dueAt) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Assignee(UUID userId, String displayName) {
    }
}
