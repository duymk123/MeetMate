package vn.meetmate.team.client;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import vn.meetmate.team.common.ErrorCode;
import vn.meetmate.team.exception.BusinessException;
import java.util.Set;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class MemberDirectoryTest {
    @Test
    void postsMemberIdsAndRequiresAProfileForEachMember() {
        var builder = RestClient.builder().baseUrl("http://auth.test");
        var server = MockRestServiceServer.bindTo(builder).build();
        var directory = new MemberDirectory(builder.build());
        var user = UUID.randomUUID();
        String requestBody = "{\"userIds\":[\"" + user + "\"]}";
        String body = """
                [{"userId":"%s","email":"nam@example.com","displayName":"Nam","fullName":"Trần Nam",
                  "avatarUrl":"https://example.com/nam.png","status":"ACTIVE"}]
                """.formatted(user);
        server.expect(requestTo("http://auth.test/internal/users/batch")).andExpect(method(HttpMethod.POST))
                .andExpect(content().json(requestBody)).andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://auth.test/internal/users/batch")).andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
        assertThat(directory.profiles(Set.of(user)).get(user)).isEqualTo(new MemberDirectory.Profile(
                user, "nam@example.com", "Nam", "Trần Nam", "https://example.com/nam.png"));
        assertThatThrownBy(() -> directory.profiles(Set.of(user))).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.SERVICE_UNAVAILABLE));
        server.verify();
    }
}
