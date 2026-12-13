package vn.meetmate.meeting.common;

/** Trạng thái người được mời. Không xóa dòng; bỏ người là chuyển REMOVED. */
public enum ParticipantStatus {
    INVITED,
    JOINED,
    LEFT,
    REMOVED
}
