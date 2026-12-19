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

import java.util.Optional;
import java.util.UUID;

/**
 * Kênh ra của hub: frame MESSAGE của /topic/meetings/{id}/** gửi tới phiên đã mất quyền cuộc họp đó thành ERROR
 * FORBIDDEN, server đóng kết nối. Desktop bỏ subscription /topic/meetings/**, nối lại và gọi REST (desktop.md, mục "Mất
 * quyền topic").
 */
@Component
public class RevokedTopicInterceptor implements ChannelInterceptor {
    private final RealtimeSessions sessions;

    public RevokedTopicInterceptor(RealtimeSessions sessions) {
        this.sessions = sessions;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        if (SimpMessageHeaderAccessor.getMessageType(message.getHeaders()) != SimpMessageType.MESSAGE) return message;
        String sessionId = SimpMessageHeaderAccessor.getSessionId(message.getHeaders());
        Optional<UUID> meetingId = SubscriptionPolicy.meetingOf(
                SimpMessageHeaderAccessor.getDestination(message.getHeaders()));
        if (meetingId.isEmpty() || !sessions.revoked(sessionId, meetingId.get())) return message;
        StompHeaderAccessor error = StompHeaderAccessor.create(StompCommand.ERROR);
        error.setMessage(RealtimeAccessException.FORBIDDEN);
        error.setSessionId(sessionId);
        return MessageBuilder.createMessage(new byte[0], error.getMessageHeaders());
    }
}
