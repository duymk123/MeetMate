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
import vn.meetmate.task.dto.request.CreateTaskRequest;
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
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;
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

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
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
            return new CreateResult(views.detail(actor, saved, creator.isOwner()), true);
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
        boolean owner = teamClient.findMember(task.getTeamId(), actor.userId())
                .map(TeamClient.InternalMember::isOwner).orElse(false);
        return Optional.of(new CreateResult(views.detail(actor, task, owner), false));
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
