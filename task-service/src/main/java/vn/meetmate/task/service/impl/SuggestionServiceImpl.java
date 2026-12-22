package vn.meetmate.task.service.impl;

import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.meetmate.task.client.MeetingClient;
import vn.meetmate.task.client.TeamClient;
import vn.meetmate.task.common.Actor;
import vn.meetmate.task.common.ErrorCode;
import vn.meetmate.task.common.TaskStatus;
import vn.meetmate.task.dto.request.ReviewSuggestionsRequest;
import vn.meetmate.task.dto.request.ReviewSuggestionsRequest.Action;
import vn.meetmate.task.dto.request.ReviewSuggestionsRequest.Decision;
import vn.meetmate.task.dto.request.SuggestionEdits;
import vn.meetmate.task.dto.response.ReviewSuggestionsResponse;
import vn.meetmate.task.dto.response.ReviewSuggestionsResponse.Outcome;
import vn.meetmate.task.dto.response.SuggestionListResponse;
import vn.meetmate.task.dto.response.TaskDetailResponse;
import vn.meetmate.task.entity.Task;
import vn.meetmate.task.entity.TaskHistory;
import vn.meetmate.task.exception.BusinessException;
import vn.meetmate.task.messaging.KafkaTopics;
import vn.meetmate.task.messaging.OutboxWriter;
import vn.meetmate.task.messaging.TaskEvents;
import vn.meetmate.task.repository.TaskHistoryRepository;
import vn.meetmate.task.repository.TaskRepository;
import vn.meetmate.task.service.SuggestionService;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class SuggestionServiceImpl implements SuggestionService {
    private static final Set<TaskStatus> PENDING = Set.of(TaskStatus.SUGGESTED);
    private static final Set<TaskStatus> PENDING_AND_REJECTED = Set.of(TaskStatus.SUGGESTED, TaskStatus.REJECTED);

    private final TaskRepository tasks;
    private final TaskHistoryRepository history;
    private final TeamClient teamClient;
    private final MeetingClient meetingClient;
    private final TaskViewAssembler views;
    private final OutboxWriter outbox;
    private final Clock clock;
    private final TransactionTemplate tx;

    public SuggestionServiceImpl(TaskRepository tasks, TaskHistoryRepository history, TeamClient teamClient,
                                 MeetingClient meetingClient, TaskViewAssembler views, OutboxWriter outbox,
                                 Clock clock, PlatformTransactionManager transactionManager) {
        this.tasks = tasks;
        this.history = history;
        this.teamClient = teamClient;
        this.meetingClient = meetingClient;
        this.views = views;
        this.outbox = outbox;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    @Override
    public SuggestionListResponse list(Actor actor, UUID meetingId, UUID teamId, boolean includeRejected) {
        if (meetingId == null && teamId == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "meetingId or teamId is required");
        }
        Set<TaskStatus> statuses = includeRejected ? PENDING_AND_REJECTED : PENDING;
        List<Task> found;
        Set<UUID> managedTeams = new HashSet<>();
        if (meetingId != null) {
            MeetingClient.InternalMeeting meeting = meetingClient.getMeeting(meetingId);
            if (teamId != null && !teamId.equals(meeting.teamId())) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Meeting not found");
            }
            // Chủ trì cũng phải còn là thành viên nhóm (người dùng đồng ý ở DUY-22 đến DUY-25).
            TeamClient.InternalMember member = teamClient.findMember(meeting.teamId(), actor.userId())
                    .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Meeting not found"));
            if (member.managesTasks()) {
                managedTeams.add(meeting.teamId());
            } else if (!actor.userId().equals(meeting.hostId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "Only the host or a team task manager can review");
            }
            found = tasks.findByMeetingIdAndStatusInOrderByCreatedAtAscIdAsc(meetingId, statuses);
        } else {
            TeamClient.InternalMember member = teamClient.findMember(teamId, actor.userId())
                    .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Team not found"));
            if (member.managesTasks()) {
                managedTeams.add(teamId);
                found = tasks.findByTeamIdAndStatusInOrderByMeetingStartedAtDescCreatedAtAscIdAsc(teamId, statuses);
            } else {
                found = tasks.findByTeamIdAndMeetingHostIdAndStatusInOrderByMeetingStartedAtDescCreatedAtAscIdAsc(
                        teamId, actor.userId(), statuses);
            }
        }
        int pending = (int) found.stream().filter(task -> task.getStatus() == TaskStatus.SUGGESTED).count();
        return new SuggestionListResponse(pending, views.details(actor, found, managedTeams));
    }

    @Override
    public ReviewSuggestionsResponse review(Actor actor, ReviewSuggestionsRequest request) {
        List<Decision> decisions = request.decisions();
        Set<UUID> ids = decisions.stream().map(Decision::taskId).collect(Collectors.toSet());
        Map<UUID, Task> loaded = tasks.findAllById(ids).stream()
                .collect(Collectors.toMap(Task::getId, Function.identity()));

        // Bước 1, chưa ghi gì: quyền (E1) và người phụ trách (BR-TASK-01). team-service lỗi thì cả request 503.
        Map<UUID, Optional<TeamClient.InternalMember>> roles = new HashMap<>();
        Set<UUID> visible = new HashSet<>();
        Set<UUID> managedTeams = new HashSet<>();
        for (Task task : loaded.values()) {
            Optional<TeamClient.InternalMember> member = roles.computeIfAbsent(task.getTeamId(),
                    team -> teamClient.findMember(team, actor.userId()));
            // Không còn là thành viên, kể cả chủ trì: báo NOT_FOUND cho việc đó, không lộ việc của nhóm khác.
            if (member.isEmpty()) {
                continue;
            }
            if (member.get().managesTasks()) {
                managedTeams.add(task.getTeamId());
            }
            if (actor.userId().equals(task.getMeetingHostId()) || managedTeams.contains(task.getTeamId())) {
                visible.add(task.getId());
            } else {
                throw new BusinessException(ErrorCode.FORBIDDEN, "Only the host or a team task manager can review");
            }
        }
        Map<String, Boolean> assigneeOk = new HashMap<>();
        for (Decision decision : decisions) {
            Task task = loaded.get(decision.taskId());
            if (decision.action() != Action.ACCEPT || task == null || !visible.contains(task.getId())) {
                continue;
            }
            UUID assignee = finalAssignee(task, decision.edits());
            if (assignee != null) {
                assigneeOk.computeIfAbsent(memberKey(task.getTeamId(), assignee),
                        key -> teamClient.findMember(task.getTeamId(), assignee).isPresent());
            }
        }

        // Bước 2: mỗi quyết định một transaction.
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        List<Pending> pending = new ArrayList<>();
        for (Decision decision : decisions) {
            UUID taskId = decision.taskId();
            if (!visible.contains(taskId)) {
                pending.add(new Pending(taskId, Outcome.FAILED, ErrorCode.NOT_FOUND.name()));
                continue;
            }
            try {
                Outcome outcome = tx.execute(status -> apply(actor, decision, assigneeOk, now));
                pending.add(new Pending(taskId, outcome, null));
            } catch (BusinessException error) {
                pending.add(new Pending(taskId, Outcome.FAILED, error.getErrorCode().name()));
            } catch (ObjectOptimisticLockingFailureException error) {
                pending.add(new Pending(taskId, Outcome.FAILED, ErrorCode.CONCURRENT_UPDATE.name()));
            }
        }

        // Trạng thái hiện tại của các việc, tên người lấy một lần sau khi mọi transaction đã commit.
        Map<UUID, TaskDetailResponse> details = views.details(actor, tasks.findAllById(visible), managedTeams).stream()
                .collect(Collectors.toMap(TaskDetailResponse::taskId, Function.identity()));
        return new ReviewSuggestionsResponse(pending.stream()
                .map(item -> new ReviewSuggestionsResponse.Result(item.taskId(), item.outcome(), item.errorCode(),
                        details.get(item.taskId())))
                .toList());
    }

    private Outcome apply(Actor actor, Decision decision, Map<String, Boolean> assigneeOk, Instant now) {
        Task task = tasks.findById(decision.taskId())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Task not found"));
        // E3: đã được người khác duyệt.
        if (task.getStatus() != TaskStatus.SUGGESTED) {
            throw new BusinessException(ErrorCode.INVALID_STATE, "Task is no longer suggested");
        }
        if (!decision.version().equals(task.getVersion())) {
            throw new BusinessException(ErrorCode.CONCURRENT_UPDATE, "Task has changed");
        }
        UUID me = actor.userId();
        if (decision.action() == Action.REJECT) {
            if (decision.edits() != null) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR, "edits: only allowed with ACCEPT");
            }
            transition(task, TaskStatus.REJECTED, me, now);
            return Outcome.REJECTED;
        }
        UUID assignee = finalAssignee(task, decision.edits());
        if (assignee != null) {
            Boolean ok = assigneeOk.get(memberKey(task.getTeamId(), assignee));
            if (ok == null) {
                // Người phụ trách khác lúc kiểm ở bước 1: việc đã đổi giữa chừng.
                throw new BusinessException(ErrorCode.CONCURRENT_UPDATE, "Task has changed");
            }
            if (!ok) {
                throw new BusinessException(ErrorCode.ASSIGNEE_NOT_TEAM_MEMBER, "Assignee is not a team member");
            }
        }
        applyEdits(task, decision.edits(), me, now);
        transition(task, TaskStatus.OPEN, me, now);
        if (task.getAssigneeId() != null) {
            // Việc gợi ý chưa giao cho ai nên previousAssigneeId null.
            outbox.append(KafkaTopics.TASK_ASSIGNED, task.getId(), now,
                    TaskEvents.assigned(task, null, me, TaskEvents.AssignReason.REVIEW_ACCEPTED));
        }
        return Outcome.ACCEPTED;
    }

    /** Đổi trạng thái, ghi lịch sử và task.status-changed (BR-TASK-06, BR-TASK-07). */
    private void transition(Task task, TaskStatus to, UUID me, Instant now) {
        TaskStatus from = task.getStatus();
        task.setStatus(to);
        task.setReviewedBy(me);
        task.setReviewedAt(now);
        tasks.saveAndFlush(task);
        history.save(TaskHistory.status(task.getId(), from.name(), to.name(), me, now));
        outbox.append(KafkaTopics.TASK_STATUS_CHANGED, task.getId(), now,
                TaskEvents.statusChanged(task, from, me, null));
    }

    /** Sửa trước khi chấp nhận; mỗi trường đổi một dòng lịch sử. */
    private void applyEdits(Task task, SuggestionEdits edits, UUID me, Instant now) {
        if (edits == null) {
            return;
        }
        if (edits.isTitleSet() && !edits.getTitle().equals(task.getTitle())) {
            record(task, "title", task.getTitle(), edits.getTitle(), me, now);
            task.setTitle(edits.getTitle());
        }
        if (edits.isDescriptionSet()) {
            String description = edits.getDescription() == null || edits.getDescription().isBlank() ? null
                    : edits.getDescription();
            if (!Objects.equals(description, task.getDescription())) {
                record(task, "description", task.getDescription(), description, me, now);
                task.setDescription(description);
            }
        }
        if (edits.isAssigneeIdSet() && !Objects.equals(edits.getAssigneeId(), task.getAssigneeId())) {
            record(task, "assigneeId", text(task.getAssigneeId()), text(edits.getAssigneeId()), me, now);
            task.setAssigneeId(edits.getAssigneeId());
        }
        if (edits.isDueAtSet()) {
            Instant dueAt = edits.getDueAt() == null ? null : edits.getDueAt().truncatedTo(ChronoUnit.MICROS);
            if (!Objects.equals(dueAt, task.getDueAt())) {
                record(task, "dueAt", text(task.getDueAt()), text(dueAt), me, now);
                task.changeDueAt(dueAt);
            }
        }
        if (edits.isPrioritySet() && edits.getPriority() != task.getPriority()) {
            record(task, "priority", task.getPriority().name(), edits.getPriority().name(), me, now);
            task.setPriority(edits.getPriority());
        }
    }

    private void record(Task task, String field, String oldValue, String newValue, UUID me, Instant now) {
        history.save(TaskHistory.field(task.getId(), field, oldValue, newValue, me, now));
    }

    private static UUID finalAssignee(Task task, SuggestionEdits edits) {
        return edits != null && edits.isAssigneeIdSet() ? edits.getAssigneeId() : task.getAssigneeId();
    }

    private static String memberKey(UUID teamId, UUID userId) {
        return teamId + "/" + userId;
    }

    private static String text(Object value) {
        return value == null ? null : value.toString();
    }

    private record Pending(UUID taskId, Outcome outcome, String errorCode) {
    }
}
