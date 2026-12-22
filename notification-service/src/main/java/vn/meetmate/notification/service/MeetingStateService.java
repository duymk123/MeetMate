package vn.meetmate.notification.service;

import vn.meetmate.notification.messaging.event.MeetingEnded;
import vn.meetmate.notification.messaging.event.MeetingPauseChanged;
import vn.meetmate.notification.messaging.event.ParticipantJoined;
import vn.meetmate.notification.messaging.event.ParticipantLeft;
import vn.meetmate.notification.messaging.event.ParticipantMediaChanged;

/**
 * MINH-18: sự kiện chỉ cần đẩy /topic/meetings/{id}/state, không tạo thông báo. Mỗi message được claim
 * processed_events (BR-NOTI-01) rồi đẩy sau commit.
 */
public interface MeetingStateService {

    void paused(MeetingPauseChanged event);

    void resumed(MeetingPauseChanged event);

    void ended(MeetingEnded event);

    void participantJoined(ParticipantJoined event);

    /** reason REMOVED thì người đó mất quyền nhận tiếp topic của cuộc họp (BR-TRANS-03). */
    void participantLeft(ParticipantLeft event);

    /** Mic hoặc camera của MeetMate trên máy một người đổi (UC-MEET-05 A6): desktop tải lại danh sách người. */
    void participantMediaChanged(ParticipantMediaChanged event);
}
