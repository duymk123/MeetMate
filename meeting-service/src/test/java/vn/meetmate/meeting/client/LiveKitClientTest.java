package vn.meetmate.meeting.client;

import com.nimbusds.jose.crypto.MACVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import vn.meetmate.meeting.common.ErrorCode;
import vn.meetmate.meeting.config.CallProperties;
import vn.meetmate.meeting.exception.BusinessException;

import java.text.ParseException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

/** C18: vé LiveKit và hai lệnh RoomService. */
class LiveKitClientTest {
    private static final UUID MEETING = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    private static final UUID MINH = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final Instant NOW = Instant.parse("2026-12-23T03:00:00Z");
    private static final String URL = "wss://meetmate-test.livekit.cloud";
    private static final String SECRET = "test-secret-test-secret-test-secret-1234";
    private static final CallProperties PROPERTIES = new CallProperties(URL + "/", "APItest", SECRET, null);

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final LiveKitClient client = client(PROPERTIES);

    @Test
    void ticketLetsOnePersonIntoOneRoomForTenMinutes() throws Exception {
        LiveKitClient.Ticket ticket = client.ticket(MEETING, MINH);

        assertThat(ticket.url()).isEqualTo(URL);
        assertThat(ticket.expiresAt()).isEqualTo(NOW.plusSeconds(600));
        SignedJWT jwt = SignedJWT.parse(ticket.token());
        assertThat(jwt.verify(new MACVerifier(SECRET))).isTrue();
        JWTClaimsSet claims = jwt.getJWTClaimsSet();
        assertThat(claims.getIssuer()).isEqualTo("APItest");
        assertThat(claims.getSubject()).isEqualTo(MINH.toString());
        assertThat(claims.getExpirationTime().toInstant()).isEqualTo(NOW.plusSeconds(600));
        assertThat(claims.getNotBeforeTime().toInstant()).isEqualTo(NOW.minusSeconds(60));
        // Không có tên, email, tiêu đề; không có quyền quản lý phòng.
        assertThat(claims.getClaims()).containsOnlyKeys("iss", "sub", "nbf", "exp", "video");
        assertThat(claims.getJSONObjectClaim("video"))
                .containsEntry("room", MEETING.toString())
                .containsEntry("roomJoin", true)
                .containsEntry("canPublishData", false)
                .containsEntry("canPublishSources", List.of("microphone", "camera", "screen_share"))
                .doesNotContainKeys("roomAdmin", "roomCreate", "roomList", "roomRecord");
        assertThat(ticket.toString()).doesNotContain(ticket.token());
    }

    @Test
    void missingOrWrongConfigurationIsReportedAsUnavailable() {
        for (CallProperties bad : List.of(new CallProperties(null, null, null, null),
                new CallProperties(URL, "APItest", "", null), new CallProperties(URL, "", SECRET, null),
                new CallProperties("https://meetmate-test.livekit.cloud", "APItest", SECRET, null),
                new CallProperties("wss://livekit.cloud.example.com", "APItest", SECRET, null),
                new CallProperties(URL, "APItest", "short", null),
                // Dán nhầm chuỗi dấu chấm che của trang LiveKit.
                new CallProperties(URL, "APItest", "•".repeat(32), null))) {
            assertThatThrownBy(() -> client(bad).ticket(MEETING, MINH)).isInstanceOfSatisfying(BusinessException.class,
                    error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.CALL_SERVICE_UNAVAILABLE));
        }
        assertThat(PROPERTIES.toString()).doesNotContain(SECRET).doesNotContain("APItest");
    }

    @Test
    void deletesRoomWithRoomCreateGrant() {
        server.expect(requestTo("https://meetmate-test.livekit.cloud/twirp/livekit.RoomService/DeleteRoom"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().json("{\"room\":\"" + MEETING + "\"}", true))
                .andExpect(request -> assertThat(videoGrant(request.getHeaders()))
                        .containsExactlyEntriesOf(java.util.Map.of("roomCreate", true)))
                .andRespond(withStatus(HttpStatus.OK).contentType(MediaType.APPLICATION_JSON).body("{}"));
        client.deleteRoom(MEETING);
        server.verify();
    }

    @Test
    void removesParticipantAndTreatsMissingRoomAsDone() {
        server.expect(requestTo("https://meetmate-test.livekit.cloud/twirp/livekit.RoomService/RemoveParticipant"))
                .andExpect(content().json("{\"room\":\"" + MEETING + "\",\"identity\":\"" + MINH + "\"}", true))
                .andExpect(request -> assertThat(videoGrant(request.getHeaders()))
                        .containsEntry("roomAdmin", true).containsEntry("room", MEETING.toString()))
                .andRespond(withStatus(HttpStatus.NOT_FOUND).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"code\":\"not_found\"}"));
        assertThatCode(() -> client.removeParticipant(MEETING, MINH)).doesNotThrowAnyException();
    }

    @Test
    void otherFailuresAreThrownForRetry() {
        server.expect(requestTo("https://meetmate-test.livekit.cloud/twirp/livekit.RoomService/DeleteRoom"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        assertThatThrownBy(() -> client.deleteRoom(MEETING)).isInstanceOf(RestClientResponseException.class);
    }

    private LiveKitClient client(CallProperties properties) {
        return new LiveKitClient(properties, Clock.fixed(NOW, ZoneOffset.UTC), builder);
    }

    private static java.util.Map<String, Object> videoGrant(HttpHeaders headers) {
        String token = headers.getFirst(HttpHeaders.AUTHORIZATION).substring("Bearer ".length());
        try {
            return SignedJWT.parse(token).getJWTClaimsSet().getJSONObjectClaim("video");
        } catch (ParseException error) {
            throw new AssertionError(error);
        }
    }
}
