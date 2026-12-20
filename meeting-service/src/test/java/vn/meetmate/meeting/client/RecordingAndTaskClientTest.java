package vn.meetmate.meeting.client;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import vn.meetmate.meeting.common.ErrorCode;
import vn.meetmate.meeting.exception.BusinessException;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

/** DUY-31, DUY-32: GET /internal/recordings/{id} của ai-service và GET /internal/tasks của task-service. */
class RecordingAndTaskClientTest {
    private static final UUID RECORDING = UUID.fromString("77777777-7777-4777-8777-777777777777");
    private static final UUID MEETING = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    private static final UUID TEAM = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    private static final UUID LAN = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final String RECORDING_URL = "http://ai-service/internal/recordings/" + RECORDING + "?userId=" + LAN;
    private static final String TASKS_URL = "http://task-service/internal/tasks?meetingId=" + MEETING;

    @Test
    void readsRecordingSchema() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://ai-service");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(RECORDING_URL)).andExpect(method(HttpMethod.GET))
                .andRespond(withStatus(HttpStatus.OK).contentType(MediaType.APPLICATION_JSON).body("""
                        {"recordingId":"%s","ownerId":"%s","teamId":"%s","status":"READY","durationSeconds":3600,
                         "sizeBytes":52428800,"format":"m4a","meetingId":null}""".formatted(RECORDING, LAN, TEAM)));

        AiClient.Recording recording = new AiClient(builder.build()).recording(RECORDING, LAN);

        assertThat(recording.status()).isEqualTo(AiClient.RecordingStatus.READY);
        assertThat(recording.durationSeconds()).isEqualTo(3600);
        assertThat(recording.teamId()).isEqualTo(TEAM);
        server.verify();
    }

    @Test
    void recordingNotFoundIsNotReadyAndOtherErrorsAreUnavailable() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://ai-service");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        AiClient client = new AiClient(builder.build());
        server.expect(requestTo(RECORDING_URL)).andRespond(withStatus(HttpStatus.NOT_FOUND));
        server.expect(requestTo(RECORDING_URL)).andRespond(withStatus(HttpStatus.BAD_GATEWAY));
        server.expect(requestTo(RECORDING_URL)).andRespond(withStatus(HttpStatus.OK)
                .contentType(MediaType.APPLICATION_JSON).body("{\"recordingId\":\"%s\"}".formatted(RECORDING)));

        assertThatThrownBy(() -> client.recording(RECORDING, LAN)).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.RECORDING_NOT_READY));
        assertThatThrownBy(() -> client.recording(RECORDING, LAN)).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.AI_SERVICE_UNAVAILABLE));
        assertThatThrownBy(() -> client.recording(RECORDING, LAN)).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.AI_SERVICE_UNAVAILABLE));
        server.verify();
    }

    @Test
    void readsMeetingTasksAndMapsErrorsToExportFailed() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://task-service");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        TaskClient client = new TaskClient(builder.build());
        server.expect(requestTo(TASKS_URL)).andExpect(method(HttpMethod.GET))
                .andRespond(withStatus(HttpStatus.OK).contentType(MediaType.APPLICATION_JSON).body("""
                        [{"taskId":"cccccccc-cccc-4ccc-8ccc-cccccccccccc","teamId":"%s","title":"Viết báo cáo",
                          "status":"IN_PROGRESS","priority":"HIGH","overdue":false,"version":2,
                          "assignee":{"userId":"%s","displayName":"Lan","avatarUrl":null},
                          "dueAt":"2026-12-17T10:00:00Z"}]""".formatted(TEAM, LAN)));
        server.expect(requestTo(TASKS_URL)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        List<TaskClient.TaskSummary> tasks = client.meetingTasks(MEETING);
        assertThat(tasks).singleElement().satisfies(task -> {
            assertThat(task.title()).isEqualTo("Viết báo cáo");
            assertThat(task.status()).isEqualTo("IN_PROGRESS");
            assertThat(task.assignee().displayName()).isEqualTo("Lan");
            assertThat(task.dueAt()).isEqualTo(Instant.parse("2026-12-17T10:00:00Z"));
        });
        assertThatThrownBy(() -> client.meetingTasks(MEETING)).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.EXPORT_FAILED));
        server.verify();
    }
}
