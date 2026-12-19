package vn.meetmate.focus.client;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseCreator;
import org.springframework.web.client.RestClient;
import vn.meetmate.focus.common.ErrorCode;
import vn.meetmate.focus.exception.BusinessException;

import java.io.IOException;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class MeetingClientTest {
    private static final UUID MEETING = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    private static final UUID HA = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final String BASE = "http://meeting-service";
    private static final String BODY = """
            {"meetingId":"%s","teamId":"aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa","userId":"%s","displayName":"Hà",
             "role":"PARTICIPANT","status":"JOINED","meetingStatus":"LIVE","consentValid":true,"sendsAudio":false}"""
            .formatted(MEETING, HA);

    private MockRestServiceServer server;
    private MeetingClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE);
        server = MockRestServiceServer.bindTo(builder).build();
        client = new MeetingClient(builder.build());
    }

    @Test
    void readsParticipantRights() {
        respond(withSuccess(BODY, MediaType.APPLICATION_JSON));

        assertThat(client.getParticipant(MEETING, HA))
                .isEqualTo(new MeetingClient.Participant(HA, "Hà", "JOINED", "LIVE", true));
        server.verify();
    }

    @Test
    void notInvitedBecomesNotFound() {
        respond(withStatus(HttpStatus.NOT_FOUND).contentType(MediaType.APPLICATION_JSON)
                .body("{\"code\":\"NOT_A_PARTICIPANT\"}"));
        expectError(ErrorCode.NOT_FOUND);
    }

    @Test
    void otherFailuresBecomeMeetingServiceUnavailable() {
        for (ResponseCreator response : new ResponseCreator[]{withStatus(HttpStatus.BAD_GATEWAY),
                withStatus(HttpStatus.FORBIDDEN), withException(new IOException("timeout")),
                withSuccess("", MediaType.APPLICATION_JSON),
                // meeting-service bản cũ chưa trả displayName.
                withSuccess(BODY.replace("\"displayName\":\"Hà\",", ""), MediaType.APPLICATION_JSON),
                withSuccess(BODY.replace(HA.toString(), MEETING.toString()), MediaType.APPLICATION_JSON)}) {
            setUp();
            respond(response);
            expectError(ErrorCode.MEETING_SERVICE_UNAVAILABLE);
        }
    }

    private void respond(ResponseCreator response) {
        server.expect(requestTo(BASE + "/internal/meetings/" + MEETING + "/participants/" + HA))
                .andExpect(method(HttpMethod.GET)).andRespond(response);
    }

    private void expectError(ErrorCode code) {
        assertThatThrownBy(() -> client.getParticipant(MEETING, HA)).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(code));
    }
}
