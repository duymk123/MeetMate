package vn.meetmate.task.service;

/** Nhắc hạn và báo quá hạn (UC-TASK-07, V13). Mỗi việc tối đa một lần mỗi loại cho mỗi giá trị hạn. */
public interface DueReminderService {

    /** Bước 1, 2: việc còn tối đa 24 giờ tới hạn. Trả số việc đã ghi outbox task.due-soon. */
    int remindDueSoon();

    /** Bước 3: việc vừa quá hạn. Trả số việc đã ghi outbox task.overdue. */
    int reportOverdue();
}
