package vn.meetmate.notification.realtime;

import org.springframework.messaging.Message;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.web.socket.messaging.StompSubProtocolErrorHandler;

/**
 * Frame ERROR có header message là mã lỗi (UNAUTHORIZED, FORBIDDEN) để desktop xử lý theo desktop.md, mục Realtime.
 * Lỗi khác trả INTERNAL_ERROR, không lộ chi tiết. Spring đóng kết nối ngay sau frame ERROR.
 */
public class RealtimeErrorHandler extends StompSubProtocolErrorHandler {
    @Override
    public Message<byte[]> handleClientMessageProcessingError(Message<byte[]> clientMessage, Throwable error) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.ERROR);
        accessor.setMessage(code(error));
        accessor.setLeaveMutable(true);
        StompHeaderAccessor client = clientMessage == null ? null
                : MessageHeaderAccessor.getAccessor(clientMessage, StompHeaderAccessor.class);
        return handleInternal(accessor, new byte[0], error, client);
    }

    /** Mã lỗi trong chuỗi nguyên nhân; interceptor ném qua MessageDeliveryException của channel. */
    static String code(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof RealtimeAccessException denied) return denied.code();
        }
        return "INTERNAL_ERROR";
    }
}
