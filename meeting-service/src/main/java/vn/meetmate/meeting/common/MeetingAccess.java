package vn.meetmate.meeting.common;

/**
 * MeetingSummary.access. INVITED: người gọi có trong meeting_participants và chưa REMOVED. MINUTES_ONLY: không được
 * mời nhưng là thành viên nhóm và biên bản đã phát hành (V10), chỉ mở được biên bản.
 */
public enum MeetingAccess {
    INVITED,
    MINUTES_ONLY
}
