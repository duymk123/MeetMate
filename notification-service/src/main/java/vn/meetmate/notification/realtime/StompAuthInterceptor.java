package vn.meetmate.notification.realtime;

import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Component;
import vn.meetmate.notification.common.Actor;
import vn.meetmate.notification.config.CallerAuthenticationConverter;

import java.security.Principal;
import java.time.Clock;

/**
 * Kênh vào của hub (COMMON-ARCHITECTURE mục 16). CONNECT phải có header Authorization: Bearer với access token người
 * dùng, kiểm bằng cùng JwtDecoder và converter của REST; token service bị từ chối. SUBSCRIBE kiểm theo
 * SubscriptionPolicy. Client không được SEND. Không log token (P13).
 */
@Component
public class StompAuthInterceptor implements ChannelInterceptor {
    private static final String BEARER = "Bearer ";

    private final JwtDecoder decoder;
    private final CallerAuthenticationConverter converter;
    private final SubscriptionPolicy policy;
    private final RealtimeSessions sessions;
    private final Clock clock;

    public StompAuthInterceptor(JwtDecoder decoder, CallerAuthenticationConverter converter,
                                SubscriptionPolicy policy, RealtimeSessions sessions, Clock clock) {
        this.decoder = decoder;
        this.converter = converter;
        this.policy = policy;
        this.sessions = sessions;
        this.clock = clock;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || accessor.getCommand() == null) return message;
        StompCommand command = accessor.getCommand();
        switch (command) {
            case CONNECT, STOMP -> {
                RealtimeUser user = authenticate(accessor.getFirstNativeHeader("Authorization"));
                accessor.setUser(user);
                sessions.register(accessor.getSessionId(), user);
            }
            case SUBSCRIBE -> {
                RealtimeUser user = current(accessor.getUser());
                if (!policy.allows(user.userId(), accessor.getDestination())) {
                    throw new RealtimeAccessException(RealtimeAccessException.FORBIDDEN);
                }
            }
            case SEND -> throw new RealtimeAccessException(RealtimeAccessException.FORBIDDEN);
            default -> {
                // UNSUBSCRIBE, DISCONNECT, ACK: không cần kiểm.
            }
        }
        return message;
    }

    private RealtimeUser authenticate(String header) {
        if (header == null || !header.startsWith(BEARER)) throw unauthorized();
        Jwt jwt;
        Authentication authentication;
        try {
            jwt = decoder.decode(header.substring(BEARER.length()).trim());
            authentication = converter.convert(jwt);
        } catch (JwtException | AuthenticationException invalid) {
            throw unauthorized();
        }
        if (authentication == null || !(authentication.getPrincipal() instanceof Actor actor)
                || jwt.getExpiresAt() == null) {
            throw unauthorized();
        }
        return new RealtimeUser(actor.userId(), jwt.getExpiresAt());
    }

    private RealtimeUser current(Principal principal) {
        if (!(principal instanceof RealtimeUser user) || user.expiredAt(clock.instant())) throw unauthorized();
        return user;
    }

    private static RealtimeAccessException unauthorized() {
        return new RealtimeAccessException(RealtimeAccessException.UNAUTHORIZED);
    }
}
