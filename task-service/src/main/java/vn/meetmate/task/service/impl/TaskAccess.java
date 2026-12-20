package vn.meetmate.task.service.impl;

import vn.meetmate.task.client.TeamClient;
import vn.meetmate.task.common.Actor;
import vn.meetmate.task.common.TaskOrigin;
import vn.meetmate.task.common.TaskStatus;
import vn.meetmate.task.entity.Task;

import java.util.UUID;

/**
 * Vai trò của người gọi với một việc (BR-TASK-02 đến 05). Mọi thao tác đều cần đang là thành viên nhóm; người ngoài
 * nhóm, kể cả chủ trì hay người tạo đã rời nhóm, coi như không thấy việc (người dùng đồng ý).
 */
record TaskAccess(Task task, boolean owner, boolean host, boolean creator, boolean assignee) {

    static TaskAccess of(Actor actor, Task task, TeamClient.InternalMember member) {
        UUID me = actor.userId();
        return new TaskAccess(task, member.isOwner(), me.equals(task.getMeetingHostId()),
                task.getOrigin() == TaskOrigin.MANUAL && me.equals(task.getCreatedBy()),
                me.equals(task.getAssigneeId()));
    }

    /** BR-TASK-05: SUGGESTED, REJECTED chỉ chủ trì cuộc họp nguồn và trưởng nhóm thấy. */
    boolean canView() {
        return (task.getStatus() != TaskStatus.SUGGESTED && task.getStatus() != TaskStatus.REJECTED) || owner || host;
    }

    /** BR-TASK-02. */
    boolean canEdit() {
        return owner || host || creator;
    }

    /** BR-TASK-03. */
    boolean canChangeStatus() {
        return assignee || owner || host;
    }

    /** BR-TASK-04. */
    boolean canCancel() {
        return owner || host || creator;
    }
}
