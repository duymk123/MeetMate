package vn.meetmate.task.service.impl;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.meetmate.task.common.TaskStatus;
import vn.meetmate.task.entity.Task;
import vn.meetmate.task.entity.TaskHistory;
import vn.meetmate.task.messaging.KafkaTopics;
import vn.meetmate.task.messaging.OutboxWriter;
import vn.meetmate.task.messaging.ProcessedEventClaimer;
import vn.meetmate.task.messaging.TaskEvents;
import vn.meetmate.task.messaging.event.TeamMemberRemoved;
import vn.meetmate.task.repository.TaskHistoryRepository;
import vn.meetmate.task.repository.TaskRepository;
import vn.meetmate.task.service.TeamRemovalService;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** UC-TEAM-04/05. Claim, bỏ người phụ trách, ghi lịch sử và outbox trong cùng giao dịch. */
@Service
@RequiredArgsConstructor
public class TeamRemovalServiceImpl implements TeamRemovalService {
    private final ProcessedEventClaimer claimer;
    private final TaskRepository tasks;
    private final TaskHistoryRepository history;
    private final OutboxWriter outbox;
    private final Clock clock;

    @Override
    @Transactional
    public void unassign(TeamMemberRemoved event) {
        if (!claimer.claim(event)) return;
        List<Task> affected = tasks.findByTeamIdAndAssigneeIdAndStatusInOrderById(
                event.teamId(), event.userId(), List.of(TaskStatus.OPEN, TaskStatus.IN_PROGRESS));
        Instant now = clock.instant();
        for (Task task : affected) {
            task.setAssigneeId(null);
            history.save(TaskHistory.field(task.getId(), "assigneeId", event.userId().toString(), null, null, now));
        }
        // taskVersion trong sự kiện phải là phiên bản sau khi bỏ người phụ trách.
        tasks.flush();
        for (Task task : affected) {
            outbox.append(KafkaTopics.TASK_ASSIGNED, task.getId(), now,
                    TaskEvents.assigned(task, event.userId(), null, TaskEvents.AssignReason.MEMBER_REMOVED));
        }
        outbox.append(KafkaTopics.TASKS_UNASSIGNED, event.teamId(), now, Map.of(
                "teamId", event.teamId(), "userId", event.userId(), "ownerId", event.ownerId(),
                "sourceMessageId", event.messageId(), "tasks", affected.stream()
                        .map(task -> new Item(task.getId(), task.getTitle(), task.getDueAt())).toList()));
    }

    private record Item(UUID taskId, String title, Instant dueAt) {}
}
