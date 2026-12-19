package vn.meetmate.focus.common;

/** Vì sao phiên giám sát đóng. */
public enum CloseReason {
    /** Desktop gọi POST .../close khi rời phòng. */
    CLIENT_CLOSED,
    /** Nhận participant.left trước khi desktop kịp đóng, ví dụ mất mạng quá 2 phút. */
    PARTICIPANT_LEFT,
    MEETING_ENDED
}
