package vn.meetmate.meeting.common;

/** Bản sao trạng thái job AI, cập nhật từ sự kiện của ai-service. */
public enum ProcessingStatus {
    NOT_STARTED,
    PENDING,
    TRANSCRIBING,
    SUMMARIZING,
    EXTRACTING,
    COMPLETED,
    FAILED
}
