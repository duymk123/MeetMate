package vn.meetmate.task.common;

/** Máy trạng thái công việc (mục 9.4 SYSTEM-OVERVIEW). "Quá hạn" suy ra lúc đọc, không lưu. */
public enum TaskStatus {
    SUGGESTED,
    OPEN,
    IN_PROGRESS,
    DONE,
    REJECTED,
    CANCELLED
}
