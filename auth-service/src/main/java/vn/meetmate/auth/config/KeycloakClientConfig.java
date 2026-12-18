package vn.meetmate.auth.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import vn.meetmate.auth.client.ServiceTokenProvider;

import java.time.Duration;

/**
 * RestClient gọi Keycloak (mục 12.2 COMMON-ARCHITECTURE): timeout 2 giây kết nối, 5 giây đọc như REST nội bộ.
 * keycloakOpenIdClient gọi token và logout của realm, xác thực bằng client_id, client_secret trong form.
 * keycloakAdminClient gọi Admin REST API bằng token service account của meetmate-auth-service; Keycloak trả 401 thì
 * lấy token mới và gửi lại một lần.
 */
@Configuration
public class KeycloakClientConfig {

    @Bean
    RestClient keycloakOpenIdClient(@Value("${meetmate.keycloak.server-url}") String serverUrl,
                                    @Value("${meetmate.keycloak.realm}") String realm) {
        return RestClient.builder()
                .baseUrl(serverUrl + "/realms/" + realm + "/protocol/openid-connect")
                .requestFactory(requestFactory())
                .build();
    }

    @Bean
    RestClient keycloakAdminClient(@Value("${meetmate.keycloak.server-url}") String serverUrl,
                                   @Value("${meetmate.keycloak.realm}") String realm, ServiceTokenProvider tokens) {
        return RestClient.builder()
                .baseUrl(serverUrl + "/admin/realms/" + realm)
                .requestFactory(requestFactory())
                .requestInterceptor((request, body, execution) -> {
                    request.getHeaders().set(HttpHeaders.AUTHORIZATION, "Bearer " + tokens.getToken());
                    ClientHttpResponse response = execution.execute(request, body);
                    if (response.getStatusCode().value() != HttpStatus.UNAUTHORIZED.value()) {
                        return response;
                    }
                    response.close();
                    tokens.invalidate();
                    request.getHeaders().set(HttpHeaders.AUTHORIZATION, "Bearer " + tokens.getToken());
                    return execution.execute(request, body);
                })
                .build();
    }

    private static SimpleClientHttpRequestFactory requestFactory() {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(2));
        factory.setReadTimeout(Duration.ofSeconds(5));
        return factory;
    }
}
