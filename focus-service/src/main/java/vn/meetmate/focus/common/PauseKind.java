package vn.meetmate.focus.common;

/** Vì sao phiên không được giám sát trong một khoảng. Cả hai loại đều bị trừ khỏi thời gian được giám sát. */
public enum PauseKind {
    /** Người tham gia tự tạm dừng; cộng vào self_paused_seconds. */
    SELF,
    /** Rời phòng rồi vào lại; không tính là tự tạm dừng. */
    ABSENT
}
