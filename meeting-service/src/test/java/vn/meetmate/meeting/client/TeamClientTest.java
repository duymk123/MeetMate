package vn.meetmate.meeting.client;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import vn.meetmate.meeting.common.ErrorCode;
import vn.meetmate.meeting.common.FocusLevel;
import vn.meetmate.meeting.common.LlmMode;
import vn.meetmate.meeting.exception.BusinessException;

import java.io.IOException;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class TeamClientTest {
    private static final UUID TEAM = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    private static final UUID MINH = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final String BASE = "http://team-service";

    private MockRestServiceServer server;
    private TeamClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE);
        server = MockRestServiceServer.bindTo(builder).build();
        client = new TeamClient(builder.build());
    }

    @Test
    void readsMembers() {
        server.expect(requestTo(BASE + "/internal/teams/" + TEAM + "/members")).andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        [{"teamId":"%s","userId":"11111111-1111-4111-8111-111111111111","role":"OWNER",
                          "displayName":"Lan","email":"lan@meetmate.local","joinedAt":"2026-12-01T00:00:00Z",
                          "extra":"ignored"}]""".formatted(TEAM), MediaType.APPLICATION_JSON));

        var members = client.listMembers(TEAM);

        assertThat(members).singleElement().satisfies(member -> {
            assertThat(member.displayName()).isEqualTo("Lan");
            assertThat(member.role()).isEqualTo("OWNER");
        });
    }

    @Test
    void readsMeetingDefaults() {
        server.expect(requestTo(BASE + "/internal/teams/" + TEAM + "/meeting-defaults"))
                .andRespond(withSuccess("""
                        {"teamId":"%s","teamName":"Nhóm đồ án MeetMate","timezone":"Asia/Ho_Chi_Minh",
                         "llmMode":"EXTERNAL_API","transcriptRetentionDays":90,"minutesRetentionDays":null,
                         "focusPolicy":{"focusEnabledByDefault":true,"cameraAllowed":false,"defaultLevel":"LIGHT",
                                        "appExceptions":["figma"],"version":3}}""".formatted(TEAM),
                        MediaType.APPLICATION_JSON));

        var defaults = client.meetingDefaults(TEAM);

        assertThat(defaults.llmMode()).isEqualTo(LlmMode.EXTERNAL_API);
        assertThat(defaults.minutesRetentionDays()).isNull();
        assertThat(defaults.focusPolicy().cameraAllowed()).isFalse();
        assertThat(defaults.focusPolicy().defaultLevel()).isEqualTo(FocusLevel.LIGHT);
        assertThat(defaults.focusPolicy().appExceptions()).containsExactly("figma");
    }

    @Test
    void teamNotFoundBecomesNotFound() {
        server.expect(requestTo(BASE + "/internal/teams/" + TEAM + "/members"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"code\":\"NOT_FOUND\"}"));

        assertThatThrownBy(() -> client.listMembers(TEAM)).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND));
    }

    @Test
    void serverErrorBecomesTeamServiceUnavailable() {
        server.expect(requestTo(BASE + "/internal/teams/" + TEAM + "/meeting-defaults"))
                .andRespond(withStatus(HttpStatus.BAD_GATEWAY));

        assertThatThrownBy(() -> client.meetingDefaults(TEAM)).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.TEAM_SERVICE_UNAVAILABLE));
    }

    @Test
    void connectionErrorBecomesTeamServiceUnavailable() {
        server.expect(requestTo(BASE + "/internal/teams/" + TEAM + "/members"))
                .andRespond(withException(new IOException("connection refused")));

        assertThatThrownBy(() -> client.listMembers(TEAM)).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.TEAM_SERVICE_UNAVAILABLE));
    }

    @Test
    void incompleteDefaultsBecomeTeamServiceUnavailable() {
        server.expect(requestTo(BASE + "/internal/teams/" + TEAM + "/meeting-defaults"))
                .andRespond(withSuccess("{\"teamId\":\"%s\",\"teamName\":\"Nhóm\"}".formatted(TEAM),
                        MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.meetingDefaults(TEAM)).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.TEAM_SERVICE_UNAVAILABLE));
    }

    @Test
    void readsMember() {
        server.expect(requestTo(BASE + "/internal/teams/" + TEAM + "/members/" + MINH))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        {"teamId":"%s","userId":"%s","role":"MEMBER","displayName":"Minh",
                         "email":"minh@meetmate.local","joinedAt":"2026-12-01T00:00:00Z"}""".formatted(TEAM, MINH),
                        MediaType.APPLICATION_JSON));

        assertThat(client.getMember(TEAM, MINH).role()).isEqualTo("MEMBER");
    }

    @Test
    void notAMemberBecomesNotFound() {
        server.expect(requestTo(BASE + "/internal/teams/" + TEAM + "/members/" + MINH))
                .andRespond(withStatus(HttpStatus.NOT_FOUND).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"code\":\"NOT_A_TEAM_MEMBER\"}"));

        assertThatThrownBy(() -> client.getMember(TEAM, MINH)).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND));
    }

    @Test
    void memberResponseForAnotherUserBecomesTeamServiceUnavailable() {
        server.expect(requestTo(BASE + "/internal/teams/" + TEAM + "/members/" + MINH))
                .andRespond(withSuccess("{\"teamId\":\"%s\",\"userId\":\"%s\",\"role\":\"MEMBER\"}"
                        .formatted(TEAM, UUID.randomUUID()), MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.getMember(TEAM, MINH)).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.TEAM_SERVICE_UNAVAILABLE));
    }
}
