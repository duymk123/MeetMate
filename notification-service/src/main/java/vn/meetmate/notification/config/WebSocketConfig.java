package vn.meetmate.notification.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.converter.MessageConverter;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketTransportRegistration;
import vn.meetmate.notification.realtime.RealtimeErrorHandler;
import vn.meetmate.notification.realtime.RevokedTopicInterceptor;
import vn.meetmate.notification.realtime.StompAuthInterceptor;
import vn.meetmate.notification.realtime.TokenExpiryInterceptor;

import java.util.List;

/**
 * Hub STOMP /ws/realtime (COMMON-ARCHITECTURE mục 16, notification-service-openapi.yaml). WebSocket thuần, không
 * SockJS. Origin chỉ nhận danh sách cấu hình, không dùng "*". Simple broker giữ thứ tự gửi; simple broker chỉ chạy
 * một instance, nhiều instance thì cần broker relay. Client chỉ SUBSCRIBE, không SEND.
 */
@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {
    /** Heart-beat 10000,10000 theo OpenAPI. */
    private static final long[] HEARTBEAT = {10_000, 10_000};

    private final StompAuthInterceptor authInterceptor;
    private final TokenExpiryInterceptor expiryInterceptor;
    private final RevokedTopicInterceptor revokedInterceptor;
    private final ObjectMapper json;
    private final TaskScheduler scheduler;
    private final List<String> allowedOrigins;

    public WebSocketConfig(StompAuthInterceptor authInterceptor, TokenExpiryInterceptor expiryInterceptor,
                           RevokedTopicInterceptor revokedInterceptor,
                           ObjectMapper json, @Lazy TaskScheduler messageBrokerTaskScheduler,
                           @Value("${meetmate.realtime.allowed-origins}") List<String> allowedOrigins) {
        this.authInterceptor = authInterceptor;
        this.expiryInterceptor = expiryInterceptor;
        this.revokedInterceptor = revokedInterceptor;
        this.json = json;
        this.scheduler = messageBrokerTaskScheduler;
        this.allowedOrigins = allowedOrigins.stream().map(String::trim).filter(origin -> !origin.isEmpty()).toList();
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        if (allowedOrigins.contains("*")) {
            throw new IllegalStateException("meetmate.realtime.allowed-origins không được chứa *");
        }
        registry.addEndpoint("/ws/realtime").setAllowedOrigins(allowedOrigins.toArray(String[]::new));
        registry.setErrorHandler(new RealtimeErrorHandler());
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.enableSimpleBroker("/topic", "/queue").setHeartbeatValue(HEARTBEAT).setTaskScheduler(scheduler);
        registry.setUserDestinationPrefix("/user");
        // Không có @MessageMapping: SEND bị StompAuthInterceptor chặn trước khi tới đây.
        registry.setApplicationDestinationPrefixes("/app");
        registry.setPreservePublishOrder(true);
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(authInterceptor);
    }

    @Override
    public void configureClientOutboundChannel(ChannelRegistration registration) {
        // Hết hạn token xét trước: frame đã thành ERROR thì RevokedTopicInterceptor bỏ qua.
        registration.interceptors(expiryInterceptor, revokedInterceptor);
    }

    @Override
    public void configureWebSocketTransport(WebSocketTransportRegistration registration) {
        registration.setMessageSizeLimit(64 * 1024)
                .setSendBufferSizeLimit(512 * 1024)
                .setSendTimeLimit(10_000)
                .setTimeToFirstMessage(15_000);
    }

    /** Frame đẩy ra dùng ObjectMapper của Spring Boot: Instant thành chuỗi ISO-8601 UTC như REST. */
    @Override
    public boolean configureMessageConverters(List<MessageConverter> messageConverters) {
        MappingJackson2MessageConverter converter = new MappingJackson2MessageConverter();
        converter.setObjectMapper(json);
        messageConverters.add(converter);
        return false;
    }
}
