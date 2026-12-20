package vn.meetmate.task.service.impl;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.meetmate.task.client.TeamClient;
import vn.meetmate.task.common.TaskOrigin;
import vn.meetmate.task.common.TaskStatus;
import vn.meetmate.task.entity.Task;
import vn.meetmate.task.entity.TaskHistory;
import vn.meetmate.task.entity.TaskSource;
import vn.meetmate.task.messaging.InvalidEventException;
import vn.meetmate.task.messaging.KafkaTopics;
import vn.meetmate.task.messaging.OutboxWriter;
import vn.meetmate.task.messaging.ProcessedEventClaimer;
import vn.meetmate.task.messaging.event.ActionItemsExtracted;
import vn.meetmate.task.repository.TaskHistoryRepository;
import vn.meetmate.task.repository.TaskRepository;
import vn.meetmate.task.repository.TaskSourceRepository;
import vn.meetmate.task.service.SuggestionImportService;

import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * UC-TASK-01 bước 5, 6 và A3 (database/task README, mục "Quy tắc ghi"). Gọi team-service trước transaction: lỗi thì
 * ném TEAM_SERVICE_UNAVAILABLE để listener retry rồi vào DLQ (E2), chưa ghi gì.
 */
@Service
public class SuggestionImportServiceImpl implements SuggestionImportService {
    private static final Logger log = LoggerFactory.getLogger(SuggestionImportServiceImpl.class);
    /** speaker_name, suggested_assignee_name là VARCHAR(50). */
    private static final int NAME_MAX = 50;

    private final TaskRepository tasks;
    private final TaskSourceRepository sources;
    private final TaskHistoryRepository history;
    private final TeamClient teamClient;
    private final ProcessedEventClaimer claimer;
    private final OutboxWriter outbox;
    private final Clock clock;
    private final TransactionTemplate tx;

    public SuggestionImportServiceImpl(TaskRepository tasks, TaskSourceRepository sources,
                                       TaskHistoryRepository history, TeamClient teamClient,
                                       ProcessedEventClaimer claimer, OutboxWriter outbox, Clock clock,
                                       PlatformTransactionManager transactionManager) {
        this.tasks = tasks;
        this.sources = sources;
        this.history = history;
        this.teamClient = teamClient;
        this.claimer = claimer;
        this.outbox = outbox;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    @Override
    public boolean importSuggestions(ActionItemsExtracted event) {
        List<ActionItemsExtracted.Item> items = event.items();
        Set<String> keys = new HashSet<>();
        for (ActionItemsExtracted.Item item : items) {
            if (!keys.add(item.itemKey())) {
                throw new InvalidEventException("Duplicate itemKey in actionitems.extracted");
            }
        }
        // tasks.team_name bắt buộc; message không mang tên nhóm nên hỏi team-service (docs/api/README.md).
        String teamName = items.isEmpty() ? null : teamClient.teamName(event.teamId());
        Map<UUID, Boolean> stillMember = new LinkedHashMap<>();
        items.stream().map(ActionItemsExtracted.Item::suggestedAssigneeId).filter(Objects::nonNull).distinct()
                .forEach(userId -> stillMember.put(userId,
                        teamClient.findMember(event.teamId(), userId).isPresent()));

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        Boolean processed = tx.execute(status -> {
            if (!claimer.claim(event)) {
                return false;
            }
            int replaced = event.replaceSuggested() ? tasks.deleteSuggestedByMeetingId(event.meetingId()) : 0;
            Set<String> existing = new HashSet<>(tasks.findAiItemKeys(event.meetingId(), event.generation()));
            int created = 0;
            for (ActionItemsExtracted.Item item : items) {
                if (existing.contains(item.itemKey())) {
                    continue;
                }
                UUID assignee = item.suggestedAssigneeId() != null
                        && stillMember.getOrDefault(item.suggestedAssigneeId(), false)
                        ? item.suggestedAssigneeId() : null;
                Task task = tasks.saveAndFlush(suggestion(event, item, teamName, assignee));
                sources.save(new TaskSource(task.getId(), event.meetingId(), event.jobId(), event.promptVersion(),
                        List.copyOf(item.segmentIds()), item.quote(), truncate(item.speakerName()), item.startMs(),
                        item.confidence().setScale(3, RoundingMode.HALF_UP), item.suggestedAssigneeId(),
                        truncate(item.suggestedAssigneeName()), item.originalDueText(), now));
                history.save(TaskHistory.created(task.getId(), null, now));
                created++;
            }
            outbox.append(KafkaTopics.TASKS_SUGGESTED, event.meetingId(), now,
                    suggestedPayload(event, created, replaced));
            log.info("Meeting {} generation {}: {} suggested, {} replaced", event.meetingId(), event.generation(),
                    created, replaced);
            return true;
        });
        return Boolean.TRUE.equals(processed);
    }

    private static Task suggestion(ActionItemsExtracted event, ActionItemsExtracted.Item item, String teamName,
                                   UUID assignee) {
        Task task = new Task();
        task.setId(UUID.randomUUID());
        task.setTeamId(event.teamId());
        task.setTeamName(teamName);
        task.setTitle(item.title());
        task.setDescription(item.description());
        task.setStatus(TaskStatus.SUGGESTED);
        task.setPriority(item.priority());
        task.setAssigneeId(assignee);
        task.setDueAt(item.dueAt());
        task.setOrigin(TaskOrigin.AI);
        task.setMeeting(event.meetingId(), event.meetingTitle(), event.meetingStartedAt(), event.hostId());
        task.setAiGeneration(event.generation());
        task.setAiItemKey(item.itemKey());
        return task;
    }

    private static Map<String, Object> suggestedPayload(ActionItemsExtracted event, int created, int replaced) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("meetingId", event.meetingId());
        fields.put("teamId", event.teamId());
        fields.put("hostId", event.hostId());
        fields.put("meetingTitle", event.meetingTitle());
        fields.put("generation", event.generation());
        fields.put("suggestedCount", created);
        fields.put("replacedCount", replaced);
        return fields;
    }

    private static String truncate(String name) {
        if (name == null) {
            return null;
        }
        String stripped = name.strip();
        return stripped.length() <= NAME_MAX ? stripped : stripped.substring(0, NAME_MAX);
    }
}
