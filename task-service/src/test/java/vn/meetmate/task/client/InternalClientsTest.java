package vn.meetmate.task.client;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import vn.meetmate.task.common.ErrorCode;
import vn.meetmate.task.exception.BusinessException;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** DUY-19 đến DUY-21: ánh xạ lỗi của team-service, meeting-service, auth-service. */
class InternalClientsTest {
    private static final UUID TEAM = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    private static final UUID MEETING = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    private static final UUID LAN = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID MINH = UUID.fromString("22222222-2222-4222-8222-222222222222");

    private MockRestServiceServer server;
    private RestClient restClient;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://internal");
        server = MockRestServiceServer.bindTo(builder).build();
        restClient = builder.build();
    }

    @Test
    void teamMemberAndTeamName() {
        TeamClient client = new TeamClient(restClient);
        server.expect(requestTo("http://internal/internal/teams/" + TEAM + "/members/" + MINH))
                .andRespond(withSuccess("{\"teamId\":\"" + TEAM + "\",\"userId\":\"" + MINH
                        + "\",\"role\":\"OWNER\",\"displayName\":\"Minh\",\"email\":\"minh@meetmate.local\"}",
                        MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://internal/internal/teams/" + TEAM + "/members/" + LAN))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));
        server.expect(requestTo("http://internal/internal/teams/" + TEAM + "/meeting-defaults"))
                .andRespond(withSuccess("{\"teamId\":\"" + TEAM + "\",\"teamName\":\"Nhóm đồ án\",\"timezone\":"
                        + "\"Asia/Ho_Chi_Minh\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://internal/internal/teams/" + TEAM + "/members/" + LAN))
                .andRespond(withServerError());

        assertThat(client.findMember(TEAM, MINH)).hasValueSatisfying(member -> assertThat(member.managesTasks()).isTrue());
        assertThat(client.findMember(TEAM, LAN)).isEmpty();
        assertThat(client.teamName(TEAM)).isEqualTo("Nhóm đồ án");
        assertCode(() -> client.findMember(TEAM, LAN), ErrorCode.TEAM_SERVICE_UNAVAILABLE);
        server.verify();
    }

    @Test
    void meetingNotFoundAndOutage() {
        MeetingClient client = new MeetingClient(restClient);
        server.expect(requestTo("http://internal/internal/meetings/" + MEETING))
                .andRespond(withSuccess("{\"meetingId\":\"" + MEETING + "\",\"teamId\":\"" + TEAM + "\",\"title\":"
                        + "\"Họp sprint 3\",\"status\":\"ENDED\",\"captureMode\":\"HOST_ONLY\",\"hostId\":\"" + LAN
                        + "\",\"timezone\":\"Asia/Ho_Chi_Minh\",\"startedAt\":\"2026-12-15T02:58:00Z\"}",
                        MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://internal/internal/meetings/" + MEETING))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));
        server.expect(requestTo("http://internal/internal/meetings/" + MEETING)).andRespond(withServerError());

        MeetingClient.InternalMeeting meeting = client.getMeeting(MEETING);
        assertThat(meeting.hostId()).isEqualTo(LAN);
        assertThat(meeting.startedAt()).isNotNull();
        assertCode(() -> client.getMeeting(MEETING), ErrorCode.NOT_FOUND);
        assertCode(() -> client.getMeeting(MEETING), ErrorCode.SERVICE_UNAVAILABLE);
        server.verify();
    }

    @Test
    void userNamesDegradeWhenAuthFails() {
        UserDirectory directory = new UserDirectory(restClient);
        server.expect(requestTo("http://internal/internal/users/batch")).andExpect(method(HttpMethod.POST))
                .andExpect(content().json("{\"userIds\":[\"" + LAN + "\"]}"))
                .andRespond(withSuccess("[{\"userId\":\"" + LAN + "\",\"email\":\"lan@meetmate.local\","
                        + "\"displayName\":\"Lan\",\"avatarUrl\":null}]", MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://internal/internal/users/batch")).andRespond(withServerError());

        assertThat(directory.profiles(java.util.Arrays.asList(LAN, null, LAN)).get(LAN).displayName())
                .isEqualTo("Lan");
        assertThat(directory.profiles(List.of(MINH))).isEmpty();
        assertThat(directory.profiles(List.of())).isEmpty();
        server.verify();
    }

    private static void assertCode(Runnable call, ErrorCode code) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(code));
    }
}
