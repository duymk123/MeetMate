package vn.meetmate.notification.service;

import vn.meetmate.notification.messaging.event.TeamMemberInvited;
import vn.meetmate.notification.messaging.event.TeamMemberJoined;
import vn.meetmate.notification.messaging.event.TeamMemberRemoved;

/**
 * Thông báo của nhóm (08-notification.md): mỗi sự kiện một transaction gồm claim processed_events, notifications và
 * email_deliveries (BR-NOTI-01). Email được bộ gửi định kỳ gửi sau commit.
 */
public interface TeamNotificationService {
    /** TEAM_INVITED: email luôn gửi, thông báo trong app khi email đã có tài khoản (UC-TEAM-02 bước 4). */
    void invited(TeamMemberInvited event);

    /** TEAM_MEMBER_JOINED cho trưởng nhóm. */
    void joined(TeamMemberJoined event);

    /** TEAM_MEMBER_REMOVED cho người bị trưởng nhóm xóa; tự rời thì không gửi. */
    void removed(TeamMemberRemoved event);
}
