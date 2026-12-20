package vn.meetmate.task.service.impl;

import org.springframework.stereotype.Component;
import vn.meetmate.task.client.UserDirectory;
import vn.meetmate.task.common.Actor;
import vn.meetmate.task.common.TaskOrigin;
import vn.meetmate.task.common.TaskStatus;
import vn.meetmate.task.dto.response.PersonRef;
import vn.meetmate.task.dto.response.TaskDetailResponse;
import vn.meetmate.task.dto.response.TaskPermissions;
import vn.meetmate.task.dto.response.TaskSourceResponse;
import vn.meetmate.task.entity.Task;
import vn.meetmate.task.entity.TaskSource;
import vn.meetmate.task.repository.TaskSourceRepository;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Dựng TaskDetail: nguồn từ task_sources, tên từ auth-service, quyền theo BR-TASK-02 đến 05. */
@Component
public class TaskViewAssembler {

    private final TaskSourceRepository sources;
    private final UserDirectory users;
    private final Clock clock;

    public TaskViewAssembler(TaskSourceRepository sources, UserDirectory users, Clock clock) {
        this.sources = sources;
        this.users = users;
        this.clock = clock;
    }

    /**
     * @param ownerTeamIds nhóm người gọi là trưởng nhóm (OWNER), để tính quyền
     */
    public List<TaskDetailResponse> details(Actor actor, Collection<Task> tasks, Set<UUID> ownerTeamIds) {
        if (tasks.isEmpty()) {
            return List.of();
        }
        List<UUID> aiTaskIds = tasks.stream().filter(task -> task.getOrigin() == TaskOrigin.AI).map(Task::getId)
                .toList();
        Map<UUID, TaskSource> sourceByTask = aiTaskIds.isEmpty() ? Map.of()
                : sources.findAllById(aiTaskIds).stream()
                .collect(Collectors.toMap(TaskSource::getTaskId, Function.identity()));
        List<UUID> people = new ArrayList<>();
        tasks.forEach(task -> {
            people.add(task.getAssigneeId());
            people.add(task.getCreatedBy());
        });
        Map<UUID, UserDirectory.Profile> profiles = users.profiles(people);
        Instant now = clock.instant();
        return tasks.stream().map(task -> detail(actor, task, sourceByTask.get(task.getId()), profiles,
                ownerTeamIds.contains(task.getTeamId()), now)).toList();
    }

    public TaskDetailResponse detail(Actor actor, Task task, boolean owner) {
        return details(actor, List.of(task), owner ? Set.of(task.getTeamId()) : Set.of()).getFirst();
    }

    private static TaskDetailResponse detail(Actor actor, Task task, TaskSource source,
                                             Map<UUID, UserDirectory.Profile> profiles, boolean owner, Instant now) {
        boolean overdue = task.getDueAt() != null && task.getDueAt().isBefore(now)
                && (task.getStatus() == TaskStatus.OPEN || task.getStatus() == TaskStatus.IN_PROGRESS);
        return new TaskDetailResponse(task.getId(), task.getTeamId(), task.getTeamName(), task.getTitle(),
                task.getStatus(), task.getPriority(), person(task.getAssigneeId(), profiles), task.getDueAt(), overdue,
                task.getMeetingId(), task.getMeetingTitle(), task.getOrigin() == TaskOrigin.AI, task.getUpdatedAt(),
                task.getVersion(), task.getDescription(), person(task.getCreatedBy(), profiles), task.getCreatedAt(),
                source(task, source), permissions(actor, task, owner));
    }

    static TaskPermissions permissions(Actor actor, Task task, boolean owner) {
        UUID me = actor.userId();
        boolean host = me.equals(task.getMeetingHostId());
        boolean creator = task.getOrigin() == TaskOrigin.MANUAL && me.equals(task.getCreatedBy());
        boolean assignee = me.equals(task.getAssigneeId());
        return switch (task.getStatus()) {
            case SUGGESTED -> new TaskPermissions(false, false, false, owner || host);
            case OPEN, IN_PROGRESS -> new TaskPermissions(owner || host || creator, assignee || owner || host,
                    owner || host || creator, false);
            case DONE -> new TaskPermissions(false, assignee || owner || host, false, false);
            case REJECTED, CANCELLED -> new TaskPermissions(false, false, false, false);
        };
    }

    private static PersonRef person(UUID userId, Map<UUID, UserDirectory.Profile> profiles) {
        if (userId == null) {
            return null;
        }
        UserDirectory.Profile profile = profiles.get(userId);
        String name = profile == null || profile.displayName() == null ? "" : profile.displayName();
        return new PersonRef(userId, name, profile == null ? null : profile.avatarUrl());
    }

    private static TaskSourceResponse source(Task task, TaskSource source) {
        if (source == null) {
            return null;
        }
        return new TaskSourceResponse(source.getMeetingId(), task.getMeetingTitle(), task.getMeetingStartedAt(),
                source.getSegmentIds(), source.getQuote(), source.getSpeakerName(), source.getStartMs(),
                source.getConfidence(), source.getSuggestedAssigneeName(), source.getOriginalDueText());
    }
}
