package vn.meetmate.task.service.impl;

import org.springframework.stereotype.Service;
import vn.meetmate.task.common.StatsPeriod;
import vn.meetmate.task.common.TaskOrigin;
import vn.meetmate.task.common.TaskStatus;
import vn.meetmate.task.dto.response.TaskStatsResponse;
import vn.meetmate.task.repository.TaskRepository;
import vn.meetmate.task.service.TaskStatsService;

import java.time.Clock;
import java.time.Instant;

/**
 * Cách đếm theo bản luồng DUY-35:
 * <ul>
 *   <li>tasksCreated: việc tạo trong kỳ, trừ SUGGESTED, REJECTED (gợi ý chưa thành việc). tasksFromAi là phần nguồn AI.</li>
 *   <li>suggestionsAccepted, suggestionsRejected: việc gợi ý được duyệt trong kỳ, theo reviewed_at.</li>
 *   <li>completionRate: DONE chia tasksCreated không tính CANCELLED; kỳ không có việc thì 0.</li>
 * </ul>
 */
@Service
public class TaskStatsServiceImpl implements TaskStatsService {

    private final TaskRepository tasks;
    private final Clock clock;

    public TaskStatsServiceImpl(TaskRepository tasks, Clock clock) {
        this.tasks = tasks;
        this.clock = clock;
    }

    @Override
    public TaskStatsResponse stats(StatsPeriod period) {
        Instant from = period.since(clock.instant());
        long created = 0;
        long fromAi = 0;
        long done = 0;
        long cancelled = 0;
        for (Object[] row : tasks.countCreatedSince(from)) {
            TaskStatus status = (TaskStatus) row[0];
            long count = ((Number) row[2]).longValue();
            if (status == TaskStatus.SUGGESTED || status == TaskStatus.REJECTED) {
                continue;
            }
            created += count;
            if (row[1] == TaskOrigin.AI) {
                fromAi += count;
            }
            if (status == TaskStatus.DONE) {
                done += count;
            } else if (status == TaskStatus.CANCELLED) {
                cancelled += count;
            }
        }
        long accepted = 0;
        long rejected = 0;
        for (Object[] row : tasks.countReviewedSince(from)) {
            long count = ((Number) row[1]).longValue();
            if (row[0] == TaskStatus.REJECTED) {
                rejected += count;
            } else if (row[0] != TaskStatus.SUGGESTED) {
                accepted += count;
            }
        }
        long active = created - cancelled;
        double completionRate = active == 0 ? 0 : (double) done / active;
        return new TaskStatsResponse(period, created, fromAi, accepted, rejected, completionRate);
    }
}
