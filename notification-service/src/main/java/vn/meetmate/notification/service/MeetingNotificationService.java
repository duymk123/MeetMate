package vn.meetmate.notification.service;

import vn.meetmate.notification.messaging.event.MeetingCancelled;
import vn.meetmate.notification.messaging.event.MeetingScheduled;
import vn.meetmate.notification.messaging.event.MeetingStarted;
import vn.meetmate.notification.messaging.event.MeetingUpdated;

/**
 * Thông báo và lịch nhắc của cuộc họp (UC-MEET-01, UC-MEET-02, 08-notification.md). Mỗi message một transaction:
 * claim processed_events, ghi notifications, email_deliveries, meeting_reminders.
 */
public interface MeetingNotificationService {

    /** MEETING_SCHEDULED và email mời họp cho người được mời trừ chủ trì; đặt lịch nhắc trừ khi họp ngay. */
    void scheduled(MeetingScheduled event);

    /**
     * Người mới thêm nhận MEETING_SCHEDULED, người bị bỏ nhận MEETING_CANCELLED, người còn lại nhận MEETING_UPDATED
     * (email khi đổi giờ). Dời lịch nhắc theo giờ mới.
     */
    void updated(MeetingUpdated event);

    /** MEETING_CANCELLED và email cho người được mời trừ người hủy; hủy lịch nhắc. */
    void cancelled(MeetingCancelled event);

    /** Cuộc họp đã bắt đầu (có thể sớm tới 30 phút, V06): hủy lời nhắc chưa gửi. */
    void started(MeetingStarted event);
}
