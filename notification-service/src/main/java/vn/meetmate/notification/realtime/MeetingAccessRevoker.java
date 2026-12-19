package vn.meetmate.notification.realtime;

import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.UUID;

/**
 * Người bị bỏ khỏi cuộc họp (participant.left lý do REMOVED, removedInviteeIds của meeting.updated) không được nhận
 * tiếp /topic/meetings/{id}/** (BR-TRANS-03). Xóa cache quyền để lần SUBSCRIBE sau hỏi lại meeting-service, và đánh dấu
 * các phiên đang mở để {@link RevokedTopicInterceptor} đổi frame kế tiếp thành ERROR FORBIDDEN.
 */
@Component
public class MeetingAccessRevoker {
    private final SubscriptionPolicy policy;
    private final RealtimeSessions sessions;

    public MeetingAccessRevoker(SubscriptionPolicy policy, RealtimeSessions sessions) {
        this.policy = policy;
        this.sessions = sessions;
    }

    public void revoke(UUID meetingId, Collection<UUID> userIds) {
        for (UUID userId : userIds) {
            policy.evict(meetingId, userId);
            sessions.revoke(userId, meetingId);
        }
    }

    public void restore(UUID meetingId, Collection<UUID> userIds) {
        for (UUID userId : userIds) {
            policy.evict(meetingId, userId);
            sessions.restore(userId, meetingId);
        }
    }
}
