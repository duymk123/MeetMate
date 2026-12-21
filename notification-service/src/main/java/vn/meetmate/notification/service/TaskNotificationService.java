package vn.meetmate.notification.service;

import vn.meetmate.notification.messaging.event.TaskAssigned;
import vn.meetmate.notification.messaging.event.TaskDue;
import vn.meetmate.notification.messaging.event.TaskStatusChanged;
import vn.meetmate.notification.messaging.event.TasksSuggested;
import vn.meetmate.notification.messaging.event.TasksUnassigned;

/** Thông báo công việc (MINH-23, UC-TASK-01, 02, 04, 05, UC-TEAM-04 bước 6; MINH-32, UC-TASK-07). */
public interface TaskNotificationService {

    void suggested(TasksSuggested event);

    void unassigned(TasksUnassigned event);

    void assigned(TaskAssigned event);

    void statusChanged(TaskStatusChanged event);

    /** task.due-soon: TASK_DUE_SOON cho người phụ trách, trong app và email. */
    void dueSoon(TaskDue event);

    /** task.overdue: TASK_OVERDUE cho người phụ trách và chủ trì cuộc họp nguồn (hoặc người tạo việc). */
    void overdue(TaskDue event);
}
