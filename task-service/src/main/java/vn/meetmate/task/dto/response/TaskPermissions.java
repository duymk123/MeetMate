package vn.meetmate.task.dto.response;

/** permissions của TaskDetail: desktop dùng để ẩn, hiện nút (BR-TASK-02 đến 05). */
public record TaskPermissions(boolean canEdit, boolean canChangeStatus, boolean canCancel, boolean canReview) {
}
