package vn.meetmate.task.service;

import vn.meetmate.task.messaging.event.TeamMemberRemoved;

public interface TeamRemovalService {
    void unassign(TeamMemberRemoved event);
}
