package vn.meetmate.notification.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Map;

/**
 * Cấu hình xác minh JWT (meetmate.security). internalClients: clientId (azp) của service được gọi /internal/**
 * và role cấp cho nó, ví dụ meetmate-meeting-service = SVC_MEETING.
 */
@ConfigurationProperties("meetmate.security")
public record SecurityProperties(String issuer, String jwkSetUri, String audience, String roleClaim,
                                 Map<String, String> internalClients) {

    public SecurityProperties {
        internalClients = internalClients == null ? Map.of() : Map.copyOf(internalClients);
        audience = audience == null ? "" : audience;
    }
}
