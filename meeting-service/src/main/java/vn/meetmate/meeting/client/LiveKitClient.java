package vn.meetmate.meeting.client;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import vn.meetmate.meeting.common.ErrorCode;
import vn.meetmate.meeting.config.CallProperties;
import vn.meetmate.meeting.exception.BusinessException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * LiveKit Cloud (C18): ký vé vào phòng và gọi RoomService để đóng phòng, đưa người ra. Phòng là meetingId, người là
 * userId; không gửi tên, email hay tiêu đề cuộc họp vì LiveKit ghi hai giá trị này vào log của họ.
 */
@Component
public class LiveKitClient {
    private static final Logger log = LoggerFactory.getLogger(LiveKitClient.class);
    /** Vé có hiệu lực lùi một phút: đồng hồ máy chủ chạy nhanh hơn LiveKit một chút vẫn vào được. */
    private static final Duration CLOCK_SKEW = Duration.ofMinutes(1);
    /** Vé của chính server cho một lần gọi REST. */
    private static final Duration SERVER_TOKEN_TTL = Duration.ofMinutes(1);
    /** Không có screen_share_audio, và canPublishData = false: MeetMate chỉ gửi mic, camera, màn hình. */
    private static final List<String> PUBLISH_SOURCES = List.of("microphone", "camera", "screen_share");

    private final CallProperties properties;
    private final Clock clock;
    private final RestClient client;

    @Autowired
    public LiveKitClient(CallProperties properties, Clock clock) {
        this(properties, clock, RestClient.builder().requestFactory(requestFactory()));
    }

    LiveKitClient(CallProperties properties, Clock clock, RestClient.Builder builder) {
        this.properties = properties;
        this.clock = clock;
        this.client = builder.build();
        if (properties.incomplete()) {
            log.warn("LiveKit chưa dùng được: cần đủ LIVEKIT_URL (wss://tên-project.livekit.cloud), LIVEKIT_API_KEY và"
                    + " LIVEKIT_API_SECRET (ít nhất 32 ký tự)");
        }
    }

    public boolean configured() {
        return properties.configured();
    }

    /** Vé để desktop nối vào phòng gọi của cuộc họp. */
    public Ticket ticket(UUID meetingId, UUID userId) {
        requireConfigured();
        Instant expiresAt = clock.instant().truncatedTo(ChronoUnit.SECONDS)
                .plusSeconds(properties.tokenTtlSeconds());
        String token = sign(userId.toString(), expiresAt, Map.of(
                "roomJoin", true,
                "room", meetingId.toString(),
                "canPublish", true,
                "canPublishSources", PUBLISH_SOURCES,
                "canPublishData", false,
                "canSubscribe", true));
        return new Ticket(properties.url(), token, expiresAt);
    }

    /** Đóng phòng, mọi người bị ngắt. Phòng không có (chưa ai gọi, đã tự đóng) coi như xong. */
    public void deleteRoom(UUID meetingId) {
        call("DeleteRoom", Map.of("roomCreate", true), Map.of("room", meetingId.toString()));
    }

    /** Đưa một người ra khỏi phòng; LiveKit Cloud thu hồi luôn vé cũ của người đó. */
    public void removeParticipant(UUID meetingId, UUID userId) {
        call("RemoveParticipant", Map.of("roomAdmin", true, "room", meetingId.toString()),
                Map.of("room", meetingId.toString(), "identity", userId.toString()));
    }

    private void call(String method, Map<String, Object> grant, Map<String, Object> body) {
        requireConfigured();
        String token = sign(null, clock.instant().plus(SERVER_TOKEN_TTL), grant);
        try {
            client.post().uri(properties.httpUrl() + "/twirp/livekit.RoomService/" + method)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve().toBodilessEntity();
        } catch (RestClientResponseException error) {
            if (error.getStatusCode().value() != 404) {
                throw error;
            }
        }
    }

    private String sign(String subject, Instant expiresAt, Map<String, Object> videoGrant) {
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(properties.apiKey())
                .subject(subject)
                .notBeforeTime(Date.from(clock.instant().minus(CLOCK_SKEW)))
                .expirationTime(Date.from(expiresAt))
                .claim("video", videoGrant)
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.HS256).type(JOSEObjectType.JWT).build(),
                claims);
        try {
            jwt.sign(new MACSigner(properties.apiSecret()));
        } catch (JOSEException error) {
            throw new IllegalStateException("Cannot sign LiveKit token", error);
        }
        return jwt.serialize();
    }

    private void requireConfigured() {
        if (!properties.configured()) {
            throw new BusinessException(ErrorCode.CALL_SERVICE_UNAVAILABLE, "Video calling is not configured");
        }
    }

    private static SimpleClientHttpRequestFactory requestFactory() {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(2));
        factory.setReadTimeout(Duration.ofSeconds(5));
        return factory;
    }

    /** Vé vào phòng gọi. Không in token khi bị ghi log (P13). */
    public record Ticket(String url, String token, Instant expiresAt) {
        @Override
        public String toString() {
            return "Ticket[expiresAt=" + expiresAt + "]";
        }
    }
}
