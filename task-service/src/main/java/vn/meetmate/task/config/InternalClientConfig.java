package vn.meetmate.task.config;

import vn.meetmate.task.client.ServiceTokenProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/**
 * RestClient cho REST nội bộ (docs/api/README.md, mục "REST nội bộ"): timeout 2 giây kết nối, 5 giây đọc, gắn
 * token client_credentials. Bên nhận trả 401 thì lấy token mới và gửi lại một lần: 401 nghĩa là request chưa
 * được xử lý nên gửi lại an toàn. Client trả lỗi 4xx/5xx thành RestClientResponseException; service đổi lỗi
 * kết nối thành SERVICE_UNAVAILABLE.
 */
@Configuration
public class InternalClientConfig {

    /** RestClient gọi /internal/** của auth-service: tên người phụ trách, người tạo. */
    @Bean
    RestClient authServiceClient(@Value("${meetmate.services.auth.base-url}") String baseUrl,
                                 ServiceTokenProvider tokens) {
        return internalClient(baseUrl, tokens);
    }

    /** RestClient gọi /internal/** của meeting-service: cuộc họp nguồn của việc. */
    @Bean
    RestClient meetingServiceClient(@Value("${meetmate.services.meeting.base-url}") String baseUrl,
                                    ServiceTokenProvider tokens) {
        return internalClient(baseUrl, tokens);
    }

    /** RestClient gọi /internal/** của team-service. */
    @Bean
    RestClient teamServiceClient(@Value("${meetmate.services.team.base-url}") String baseUrl,
                                 ServiceTokenProvider tokens) {
        return internalClient(baseUrl, tokens);
    }

    private static RestClient internalClient(String baseUrl, ServiceTokenProvider tokens) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(2));
        factory.setReadTimeout(Duration.ofSeconds(5));
        return RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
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
}
