package vn.meetmate.task.service.impl;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.meetmate.task.client.TeamClient;
import vn.meetmate.task.common.TaskStatus;
import vn.meetmate.task.entity.Task;
import vn.meetmate.task.exception.BusinessException;
import vn.meetmate.task.messaging.KafkaTopics;
import vn.meetmate.task.messaging.OutboxWriter;
import vn.meetmate.task.messaging.TaskEvents;
import vn.meetmate.task.repository.TaskRepository;
import vn.meetmate.task.service.DueReminderService;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * UC-TASK-07. Mỗi việc một transaction: đặt cờ có điều kiện theo version rồi ghi outbox, nên hai instance quét
 * cùng lúc hoặc việc vừa bị sửa không sinh message trùng. Đổi hạn (UC-TASK-04) đặt lại cờ qua Task.changeDueAt (A1).
 * Múi giờ nhóm hỏi team-service một lần mỗi nhóm mỗi lượt, ngoài transaction; nhóm lỗi thì để lượt sau.
 */
@Service
public class DueReminderServiceImpl implements DueReminderService {
    private static final Logger log = LoggerFactory.getLogger(DueReminderServiceImpl.class);
    static final Duration DUE_SOON_WINDOW = Duration.ofHours(24);
    /** Số việc tối đa mỗi lượt; phần còn lại để lượt sau. */
    static final int BATCH_SIZE = 200;
    private static final Set<TaskStatus> ACTIVE = EnumSet.of(TaskStatus.OPEN, TaskStatus.IN_PROGRESS);

    private enum Kind {
        DUE_SOON(KafkaTopics.TASK_DUE_SOON),
        OVERDUE(KafkaTopics.TASK_OVERDUE);

        private final String topic;

        Kind(String topic) {
            this.topic = topic;
        }
    }

    private final TaskRepository tasks;
    private final TeamClient teamClient;
    private final OutboxWriter outbox;
    private final Clock clock;
    private final TransactionTemplate tx;

    public DueReminderServiceImpl(TaskRepository tasks, TeamClient teamClient, OutboxWriter outbox, Clock clock,
                                  PlatformTransactionManager transactionManager) {
        this.tasks = tasks;
        this.teamClient = teamClient;
        this.outbox = outbox;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    @Override
    public int remindDueSoon() {
        Instant now = clock.instant();
        // A2: việc tạo khi đã còn dưới 24 giờ cũng vào đây ở lượt kế tiếp.
        return send(tasks.findDueSoonIds(ACTIVE, now, now.plus(DUE_SOON_WINDOW), PageRequest.of(0, BATCH_SIZE)),
                Kind.DUE_SOON, now);
    }

    @Override
    public int reportOverdue() {
        Instant now = clock.instant();
        return send(tasks.findOverdueIds(ACTIVE, now, PageRequest.of(0, BATCH_SIZE)), Kind.OVERDUE, now);
    }

    private int send(List<UUID> ids, Kind kind, Instant now) {
        if (ids.isEmpty()) {
            return 0;
        }
        Map<UUID, Optional<String>> zones = new HashMap<>();
        int sent = 0;
        for (Task task : tasks.findAllById(ids)) {
            Optional<String> zone = zones.computeIfAbsent(task.getTeamId(), this::timezone);
            if (zone.isPresent() && Boolean.TRUE.equals(tx.execute(status -> mark(task, kind, zone.get(), now)))) {
                sent++;
            }
        }
        return sent;
    }

    /** Task là bản đọc trước transaction; cập nhật chỉ thành công khi version chưa đổi nên payload vẫn đúng. */
    private boolean mark(Task task, Kind kind, String zone, Instant now) {
        int updated = kind == Kind.DUE_SOON
                ? tasks.markDueSoonNotified(task.getId(), task.getVersion(), now)
                : tasks.markOverdueNotified(task.getId(), task.getVersion(), now);
        if (updated == 0) {
            return false;
        }
        outbox.append(kind.topic, task.getId(), now, TaskEvents.dueReminder(task, zone));
        return true;
    }

    private Optional<String> timezone(UUID teamId) {
        try {
            return Optional.of(teamClient.timezone(teamId));
        } catch (BusinessException error) {
            log.warn("Skip due reminders of team {} this run: {}", teamId, error.getErrorCode());
            return Optional.empty();
        }
    }
}
