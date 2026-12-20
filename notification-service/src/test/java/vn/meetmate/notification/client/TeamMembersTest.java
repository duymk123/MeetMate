package vn.meetmate.notification.client;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import vn.meetmate.notification.common.ErrorCode;
import vn.meetmate.notification.exception.BusinessException;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** GET /internal/teams/{teamId}/members của team-service (người nhận minutes.published). */
class TeamMembersTest {
    private static final UUID TEAM = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    private static final String URL = "http://team/internal/teams/" + TEAM + "/members";

    private MockRestServiceServer server;
    private TeamMembers members;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://team");
        server = MockRestServiceServer.bindTo(builder).build();
        members = new TeamMembers(builder.build());
    }

    @Test
    void readsMembers() {
        server.expect(requestTo(URL)).andExpect(method(org.springframework.http.HttpMethod.GET))
                .andRespond(withSuccess("""
                        [{"teamId":"aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa","userId":"22222222-2222-4222-8222-222222222222",
                          "role":"MEMBER","displayName":"Minh","email":"minh@example.com",
                          "joinedAt":"2026-12-01T00:00:00Z"}]
                        """, MediaType.APPLICATION_JSON));

        assertThat(members.list(TEAM)).singleElement().satisfies(member -> {
            assertThat(member.userId()).isEqualTo(UUID.fromString("22222222-2222-4222-8222-222222222222"));
            assertThat(member.email()).isEqualTo("minh@example.com");
        });
    }

    @Test
    void missingTeamHasNoMembersAndOutageIsServiceUnavailable() {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.NOT_FOUND));
        assertThat(members.list(TEAM)).isEmpty();

        server.reset();
        server.expect(requestTo(URL)).andRespond(withServerError());
        assertThatThrownBy(() -> members.list(TEAM)).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.SERVICE_UNAVAILABLE));
    }
}
