package vn.meetmate.meeting.client;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import vn.meetmate.meeting.common.ErrorCode;
import vn.meetmate.meeting.common.ProcessingStatus;
import vn.meetmate.meeting.exception.BusinessException;

import java.io.IOException;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

/** DUY-17: gọi POST /internal/meetings/{id}/reprocess theo ai-service-openapi.yaml, đổi lỗi theo UC-SUM-04. */
class AiClientTest {
    private static final UUID MEETING = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    private static final UUID LAN = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final String BASE = "http://ai-service";
    private static final String URL = BASE + "/internal/meetings/" + MEETING + "/reprocess";

    private MockRestServiceServer server;
    private AiClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE);
        server = MockRestServiceServer.bindTo(builder).build();
        client = new AiClient(builder.build());
    }

    @Test
    void readsOnlyValidAudioPolicyAndDoesNotGuessOnFailure() {
        for (int days : new int[]{0, 7, 30, 31, -1}) {
            server.reset();
            server.expect(requestTo(BASE + "/internal/audio-retention")).andExpect(method(HttpMethod.GET))
                    .andRespond(withStatus(HttpStatus.OK).contentType(MediaType.APPLICATION_JSON).body("""
                            {"audioRetentionDays":%d}
                            """.formatted(days)));
            if (days < 0 || days > 30) {
                assertThatThrownBy(client::audioRetentionDays).isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.AI_SERVICE_UNAVAILABLE));
            } else {
                assertThat(client.audioRetentionDays()).isEqualTo(days);
            }
            server.verify();
        }
    }

    @Test
    void sendsRequestAndReadsJob() {
        server.expect(requestTo(URL)).andExpect(method(HttpMethod.POST))
                .andExpect(content().json("{\"requestedBy\":\"%s\",\"reextractTasks\":true}".formatted(LAN), true))
                .andRespond(withStatus(HttpStatus.ACCEPTED).contentType(MediaType.APPLICATION_JSON).body("""
                        {"meetingId":"%s","status":"PENDING","failureReason":null,"attempt":0,
                         "reprocessCount":1,"transcriptionProgress":null,"updatedAt":"2026-12-15T05:00:00Z"}"""
                        .formatted(MEETING)));

        AiClient.ProcessingJob job = client.reprocess(MEETING, LAN, true);

        assertThat(job.status()).isEqualTo(ProcessingStatus.PENDING);
        assertThat(job.updatedAt()).isEqualTo(Instant.parse("2026-12-15T05:00:00Z"));
        server.verify();
    }

    @Test
    void conflictAndGoneKeepTheirMeaning() {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.CONFLICT));
        assertCode(ErrorCode.PROCESSING_IN_PROGRESS);
        server.reset();
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.GONE));
        assertCode(ErrorCode.TRANSCRIPT_EXPIRED);
    }

    @Test
    void distinguishesConflictCodesWhenCountersDiffer() {
        for (ErrorCode code : new ErrorCode[]{ErrorCode.REPROCESS_LIMIT_REACHED, ErrorCode.PROCESSING_IN_PROGRESS}) {
            server.reset();
            server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.CONFLICT)
                    .contentType(MediaType.APPLICATION_JSON).body("""
                            {"code":"%s","message":"test"}
                            """.formatted(code)));
            assertCode(code);
            server.verify();
        }
    }

    @Test
    void otherFailuresAreUnavailable() {
        for (HttpStatus status : new HttpStatus[]{HttpStatus.NOT_FOUND, HttpStatus.FORBIDDEN,
                HttpStatus.INTERNAL_SERVER_ERROR, HttpStatus.SERVICE_UNAVAILABLE}) {
            server.reset();
            server.expect(requestTo(URL)).andRespond(withStatus(status));
            assertCode(ErrorCode.AI_SERVICE_UNAVAILABLE);
        }
        server.reset();
        server.expect(requestTo(URL)).andRespond(withException(new IOException("timeout")));
        assertCode(ErrorCode.AI_SERVICE_UNAVAILABLE);
        server.reset();
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.ACCEPTED)
                .contentType(MediaType.APPLICATION_JSON).body("{\"meetingId\":\"%s\",\"status\":\"QUEUED\"}"
                        .formatted(MEETING)));
        assertCode(ErrorCode.AI_SERVICE_UNAVAILABLE);
        server.reset();
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.ACCEPTED)
                .contentType(MediaType.APPLICATION_JSON).body("{\"meetingId\":\"%s\",\"status\":\"PENDING\"}"
                        .formatted(UUID.randomUUID())));
        assertCode(ErrorCode.AI_SERVICE_UNAVAILABLE);
    }

    private void assertCode(ErrorCode code) {
        assertThatThrownBy(() -> client.reprocess(MEETING, LAN, false))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getErrorCode()).isEqualTo(code));
    }
}
