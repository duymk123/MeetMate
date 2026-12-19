package vn.meetmate.focus.common;

/** Trạng thái phiên giám sát. Chỉ phiên ACTIVE tính vào số người đang được giám sát. */
public enum SessionStatus {
    ACTIVE,
    SELF_PAUSED,
    CLOSED
}
