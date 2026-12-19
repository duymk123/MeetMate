package vn.meetmate.focus.common;

/**
 * Trạng thái cuộc họp trong meeting_focus_policies. focus-service không nghe meeting.paused nên ở đây chỉ chuyển từ
 * LIVE sang ENDED; trạng thái PAUSED lúc mở phiên hỏi meeting-service.
 */
public enum MeetingStatus {
    LIVE,
    PAUSED,
    ENDED
}
