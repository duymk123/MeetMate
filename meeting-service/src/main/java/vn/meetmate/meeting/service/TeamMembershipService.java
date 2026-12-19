package vn.meetmate.meeting.service;

import vn.meetmate.meeting.messaging.event.TeamMemberRemoved;

/** Phản ứng của meeting-service với sự kiện của team-service (NEN-MEET-01). */
public interface TeamMembershipService {

    /**
     * Bỏ người rời nhóm khỏi mọi cuộc họp SCHEDULED, LIVE, PAUSED của nhóm. Dedup bằng processed_events trong cùng
     * transaction. Trả số cuộc họp đã đổi; 0 khi message đã xử lý.
     */
    int memberRemoved(TeamMemberRemoved event);
}
