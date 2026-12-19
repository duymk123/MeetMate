package vn.meetmate.notification.realtime;

import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.stereotype.Component;

import java.time.Clock;

/**
 * Kênh ra của hub: token của phiên hết hạn thì không gửi MESSAGE nữa mà gửi ERROR UNAUTHORIZED, server đóng kết
 * nối. Desktop làm mới token rồi nối lại và nạp bù qua REST (COMMON-ARCHITECTURE mục 16, desktop.md).
 */
@Component
public class TokenExpiryInterceptor implements ChannelInterceptor {
    private final RealtimeSessions sessions;
    private final Clock clock;

    public TokenExpiryInterceptor(RealtimeSessions sessions, Clock clock) {
        this.sessions = sessions;
        this.clock = clock;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        String sessionId = SimpMessageHeaderAccessor.getSessionId(message.getHeaders());
        if (SimpMessageHeaderAccessor.getMessageType(message.getHeaders()) != SimpMessageType.MESSAGE
                || !sessions.expired(sessionId, clock.instant())) {
            return message;
        }
        StompHeaderAccessor error = StompHeaderAccessor.create(StompCommand.ERROR);
        error.setMessage(RealtimeAccessException.UNAUTHORIZED);
        error.setSessionId(sessionId);
        return MessageBuilder.createMessage(new byte[0], error.getMessageHeaders());
    }
}
