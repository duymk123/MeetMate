package vn.meetmate.task.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.meetmate.task.client.MeetingClient;
import vn.meetmate.task.client.TeamClient;
import vn.meetmate.task.common.Actor;
import vn.meetmate.task.common.ErrorCode;
import vn.meetmate.task.common.TaskOrigin;
import vn.meetmate.task.common.TaskStatus;
import vn.meetmate.task.dto.request.AddNoteRequest;
import vn.meetmate.task.dto.request.CreateTaskRequest;
import vn.meetmate.task.dto.request.TransitionRequest;
import vn.meetmate.task.dto.request.UpdateTaskRequest;
import vn.meetmate.task.dto.response.TaskDetailResponse;
import vn.meetmate.task.dto.response.TaskHistoryResponse;
import vn.meetmate.task.entity.Task;
import vn.meetmate.task.entity.TaskHistory;
import vn.meetmate.task.exception.BusinessException;
import vn.meetmate.task.messaging.KafkaTopics;
import vn.meetmate.task.messaging.OutboxWriter;
import vn.meetmate.task.messaging.TaskEvents;
import vn.meetmate.task.repository.TaskHistoryRepository;
import vn.meetmate.task.repository.TaskRepository;
import vn.meetmate.task.service.TaskService;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class TaskServiceImpl implements TaskService {
    private static final Pattern UUID_PATTERN =
            Pattern.compile("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

    private final TaskRepository tasks;
    private final TaskHistoryRepository history;
    private final TeamClient teamClient;
    private final MeetingClient meetingClient;
    private final TaskViewAssembler views;
    private final OutboxWriter outbox;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final TransactionTemplate readTx;

    /** UC-TASK-04: chỉ sửa được việc đang làm. SUGGESTED sửa qua /suggestions/review. */
    private static final Set<TaskStatus> EDITABLE = EnumSet.of(TaskStatus.OPEN, TaskStatus.IN_PROGRESS);
    /** UC-TASK-05 A3: không ghi chú vào việc đã hủy, bị loại hoặc chưa duyệt. */
    private static final Set<TaskStatus> NOTABLE = EnumSet.of(TaskStatus.OPEN, TaskStatus.IN_PROGRESS, TaskStatus.DONE);

    public TaskServiceImpl(TaskRepository tasks, TaskHistoryRepository history, TeamClient teamClient,
                           MeetingClient meetingClient, TaskViewAssembler views, OutboxWriter outbox,
                           ObjectMapper mapper, Clock clock, PlatformTransactionManager transactionManager) {
        this.tasks = tasks;
        this.history = history;
        this.teamClient = teamClient;
        this.meetingClient = meetingClient;
        this.views = views;
        this.outbox = outbox;
        this.mapper = mapper;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
        this.readTx = new TransactionTemplate(transactionManager);
        this.readTx.setReadOnly(true);
    }

    @Override
    public CreateResult create(Actor actor, CreateTaskRequest request, String idempotencyKey) {
        // P9: cùng key cùng nội dung trả việc cũ (200); cùng key khác nội dung trả 409.
        String key = normalizeKey(idempotencyKey);
        String hash = key == null ? null : requestHash(request);
        if (key != null) {
            Optional<CreateResult> replay = replay(actor, key, hash);
            if (replay.isPresent()) {
                return replay.get();
            }
        }

        // Không lộ nhóm người gọi không thuộc về: NOT_FOUND như nhóm không tồn tại.
        TeamClient.InternalMember creator = teamClient.findMember(request.teamId(), actor.userId())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Team not found"));
        UUID assigneeId = request.assigneeId();
        if (assigneeId != null && !assigneeId.equals(actor.userId())
                && teamClient.findMember(request.teamId(), assigneeId).isEmpty()) {
            throw new BusinessException(ErrorCode.ASSIGNEE_NOT_TEAM_MEMBER, "Assignee is not a team member");
        }
        MeetingClient.InternalMeeting meeting = null;
        if (request.meetingId() != null) {
            meeting = meetingClient.getMeeting(request.meetingId());
            if (!request.teamId().equals(meeting.teamId())) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Meeting not found");
            }
        }
        String teamName = teamClient.teamName(request.teamId());

        Instant now = now();
        Task task = newTask(actor, request, teamName, meeting, key, hash);
        try {
            Task saved = tx.execute(status -> {
                Task inserted = tasks.saveAndFlush(task);
                history.save(TaskHistory.created(inserted.getId(), actor.userId(), now));
                if (inserted.getAssigneeId() != null) {
                    outbox.append(KafkaTopics.TASK_ASSIGNED, inserted.getId(), now, TaskEvents.assigned(inserted, null,
                            actor.userId(), TaskEvents.AssignReason.CREATED));
                }
                return inserted;
            });
            // Tên người lấy từ auth-service sau khi commit, không giữ transaction trong lúc gọi mạng.
            return new CreateResult(views.detail(actor, saved, creator.managesTasks()), true);
        } catch (DataIntegrityViolationException error) {
            // Request song song cùng key thua uk_tasks_idempotency: trả việc của request thắng.
            if (key != null) {
                Optional<CreateResult> replay = replay(actor, key, hash);
                if (replay.isPresent()) {
                    return replay.get();
                }
            }
            throw error;
        }
    }


    @Override
    public TaskDetailResponse update(Actor actor, UUID taskId, UpdateTaskRequest request) {
        TaskAccess access = loadAccess(actor, taskId);
        if (!access.canEdit()) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Not allowed to edit this task");
        }
        // Kiểm trên bản đọc trước khi gọi team-service; transaction ghi kiểm lại.
        requireEditable(access.task(), request.getVersion());
        UUID newAssignee = request.isAssigneeIdSet() ? request.getAssigneeId() : null;
        if (newAssignee != null && !newAssignee.equals(access.task().getAssigneeId())
                && teamClient.findMember(access.task().getTeamId(), newAssignee).isEmpty()) {
            throw new BusinessException(ErrorCode.ASSIGNEE_NOT_TEAM_MEMBER, "Assignee is not a team member");
        }

        Instant now = now();
        Task saved = tx.execute(status -> {
            Task task = findTask(taskId);
            requireEditable(task, request.getVersion());
            UUID previousAssignee = task.getAssigneeId();
            if (!applyChanges(task, request, actor.userId(), now)) {
                return task;
            }
            Task updated = tasks.saveAndFlush(task);
            if (!Objects.equals(previousAssignee, updated.getAssigneeId())) {
                outbox.append(KafkaTopics.TASK_ASSIGNED, updated.getId(), now, TaskEvents.assigned(updated,
                        previousAssignee, actor.userId(), TaskEvents.AssignReason.REASSIGNED));
            }
            return updated;
        });
        return views.detail(actor, saved, access.manager());
    }

    @Override
    public TaskDetailResponse transition(Actor actor, UUID taskId, Transition transition, TransitionRequest request) {
        TaskAccess access = loadAccess(actor, taskId);
        boolean allowed = transition == Transition.CANCEL ? access.canCancel() : access.canChangeStatus();
        if (!allowed) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Not allowed to change this task status");
        }
        Instant now = now();
        String reason = request.reasonOrNull();
        Task saved = tx.execute(status -> {
            Task task = findTask(taskId);
            requireVersion(task, request.version());
            TaskStatus from = task.getStatus();
            if (!transition.from().contains(from)) {
                throw new BusinessException(ErrorCode.INVALID_TRANSITION, "Transition is not allowed",
                        Map.of("currentStatus", from.name()));
            }
            task.setStatus(transition.to());
            switch (transition) {
                case START -> task.setStartedAt(now);
                case COMPLETE -> task.setCompletedAt(now);
                case REOPEN -> task.setCompletedAt(null);
                case CANCEL -> task.setCancelledAt(now);
            }
            Task updated = tasks.saveAndFlush(task);
            history.save(TaskHistory.status(updated.getId(), from.name(), transition.to().name(), reason,
                    actor.userId(), now));
            outbox.append(KafkaTopics.TASK_STATUS_CHANGED, updated.getId(), now,
                    TaskEvents.statusChanged(updated, from, actor.userId(), reason));
            return updated;
        });
        return views.detail(actor, saved, access.manager());
    }

    @Override
    public TaskHistoryResponse addNote(Actor actor, UUID taskId, AddNoteRequest request) {
        TaskAccess access = loadAccess(actor, taskId);
        if (!access.assignee()) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only the assignee can add progress notes");
        }
        Instant now = now();
        TaskHistory entry = tx.execute(status -> {
            Task task = findTask(taskId);
            if (!NOTABLE.contains(task.getStatus())) {
                throw invalidState(task.getStatus());
            }
            return history.save(TaskHistory.note(taskId, request.note().strip(), actor.userId(), now));
        });
        return views.history(List.of(entry)).getFirst();
    }

    /** Việc người gọi được xem, kèm vai trò; không có thì NOT_FOUND (BR-TASK-05). */
    private TaskAccess loadAccess(Actor actor, UUID taskId) {
        Task task = readTx.execute(status -> findTask(taskId));
        TaskAccess access = teamClient.findMember(task.getTeamId(), actor.userId())
                .map(member -> TaskAccess.of(actor, task, member))
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Task not found"));
        if (!access.canView()) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Task not found");
        }
        return access;
    }

    private Task findTask(UUID taskId) {
        return tasks.findById(taskId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Task not found"));
    }

    /** Thứ tự kiểm: version trước, rồi trạng thái (người dùng đồng ý). */
    private static void requireEditable(Task task, Long version) {
        requireVersion(task, version);
        if (!EDITABLE.contains(task.getStatus())) {
            throw invalidState(task.getStatus());
        }
    }

    private static void requireVersion(Task task, Long version) {
        if (!version.equals(task.getVersion())) {
            throw new BusinessException(ErrorCode.CONCURRENT_UPDATE, "Task has changed");
        }
    }

    private static BusinessException invalidState(TaskStatus status) {
        return new BusinessException(ErrorCode.INVALID_STATE, "Task cannot be changed in its current status",
                Map.of("currentStatus", status.name()));
    }

    /** Áp các trường có trong request; mỗi trường đổi một dòng FIELD_CHANGED. Trả false khi không đổi gì. */
    private boolean applyChanges(Task task, UpdateTaskRequest request, UUID me, Instant now) {
        boolean changed = false;
        if (request.isTitleSet() && !request.getTitle().equals(task.getTitle())) {
            record(task, "title", task.getTitle(), request.getTitle(), me, now);
            task.setTitle(request.getTitle());
            changed = true;
        }
        if (request.isDescriptionSet()) {
            String description = request.getDescription() == null || request.getDescription().isBlank() ? null
                    : request.getDescription();
            if (!Objects.equals(description, task.getDescription())) {
                record(task, "description", task.getDescription(), description, me, now);
                task.setDescription(description);
                changed = true;
            }
        }
        if (request.isAssigneeIdSet() && !Objects.equals(request.getAssigneeId(), task.getAssigneeId())) {
            record(task, "assigneeId", text(task.getAssigneeId()), text(request.getAssigneeId()), me, now);
            task.setAssigneeId(request.getAssigneeId());
            changed = true;
        }
        if (request.isDueAtSet()) {
            Instant dueAt = request.getDueAt() == null ? null : request.getDueAt().truncatedTo(ChronoUnit.MICROS);
            if (!Objects.equals(dueAt, task.getDueAt())) {
                record(task, "dueAt", text(task.getDueAt()), text(dueAt), me, now);
                task.changeDueAt(dueAt);
                changed = true;
            }
        }
        if (request.isPrioritySet() && request.getPriority() != task.getPriority()) {
            record(task, "priority", task.getPriority().name(), request.getPriority().name(), me, now);
            task.setPriority(request.getPriority());
            changed = true;
        }
        return changed;
    }

    private void record(Task task, String field, String oldValue, String newValue, UUID me, Instant now) {
        history.save(TaskHistory.field(task.getId(), field, oldValue, newValue, me, now));
    }

    private static String text(Object value) {
        return value == null ? null : value.toString();
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private Optional<CreateResult> replay(Actor actor, String key, String hash) {
        Optional<Task> existing = readTx.execute(status -> tasks.findByCreatedByAndIdempotencyKey(actor.userId(), key));
        if (existing == null || existing.isEmpty()) {
            return Optional.empty();
        }
        Task task = existing.get();
        if (!hash.equals(task.getRequestHash())) {
            throw new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REUSED,
                    "Idempotency-Key was already used with a different request");
        }
        boolean manager = teamClient.findMember(task.getTeamId(), actor.userId())
                .map(TeamClient.InternalMember::managesTasks).orElse(false);
        return Optional.of(new CreateResult(views.detail(actor, task, manager), false));
    }

    private static Task newTask(Actor actor, CreateTaskRequest request, String teamName,
                                MeetingClient.InternalMeeting meeting, String key, String hash) {
        Task task = new Task();
        task.setId(UUID.randomUUID());
        task.setTeamId(request.teamId());
        task.setTeamName(teamName);
        task.setTitle(request.title());
        task.setDescription(request.description() == null || request.description().isBlank() ? null
                : request.description());
        task.setStatus(TaskStatus.OPEN);
        task.setPriority(request.priorityOrDefault());
        task.setAssigneeId(request.assigneeId());
        task.setDueAt(request.dueAt() == null ? null : request.dueAt().truncatedTo(ChronoUnit.MICROS));
        task.setOrigin(TaskOrigin.MANUAL);
        task.setCreatedBy(actor.userId());
        if (meeting != null) {
            task.setMeeting(meeting.meetingId(), meeting.title(), meeting.startedAt(), meeting.hostId());
        }
        task.setIdempotencyKey(key);
        task.setRequestHash(hash);
        return task;
    }

    private static String normalizeKey(String key) {
        if (key == null || key.isBlank()) {
            return null;
        }
        String trimmed = key.strip();
        if (!UUID_PATTERN.matcher(trimmed).matches()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Idempotency-Key: must be a UUID");
        }
        return trimmed.toLowerCase(Locale.ROOT);
    }

    /** SHA-256 của request dạng JSON; Instant chuẩn hóa về UTC nên cùng thời điểm khác múi giờ cho cùng hash. */
    private String requestHash(CreateTaskRequest request) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(mapper.writeValueAsString(request).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (JsonProcessingException | NoSuchAlgorithmException error) {
            throw new IllegalStateException("Cannot hash create task request", error);
        }
    }
}
