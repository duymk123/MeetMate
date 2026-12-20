package vn.meetmate.notification.service;

import vn.meetmate.notification.messaging.event.TaskAssigned;
import vn.meetmate.notification.messaging.event.TaskStatusChanged;
import vn.meetmate.notification.messaging.event.TasksSuggested;
import vn.meetmate.notification.messaging.event.TasksUnassigned;

/** Thông báo công việc (MINH-23, UC-TASK-01, 02, 04, 05, UC-TEAM-04 bước 6). */
public interface TaskNotificationService {

    void suggested(TasksSuggested event);

    void unassigned(TasksUnassigned event);

    void assigned(TaskAssigned event);

    void statusChanged(TaskStatusChanged event);
}
