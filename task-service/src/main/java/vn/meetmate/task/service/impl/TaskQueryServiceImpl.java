package vn.meetmate.task.service.impl;

import org.springframework.stereotype.Service;
import vn.meetmate.task.client.TeamClient;
import vn.meetmate.task.common.Actor;
import vn.meetmate.task.common.ErrorCode;
import vn.meetmate.task.common.TaskStatus;
import vn.meetmate.task.dto.response.ExtractionTaskResponse;
import vn.meetmate.task.dto.response.TaskDetailResponse;
import vn.meetmate.task.dto.response.TaskHistoryResponse;
import vn.meetmate.task.dto.response.TaskPageResponse;
import vn.meetmate.task.dto.response.TaskSummaryResponse;
import vn.meetmate.task.exception.BusinessException;
import vn.meetmate.task.repository.TaskHistoryRepository;
import vn.meetmate.task.repository.TaskRepository;
import vn.meetmate.task.repository.TaskSearch;
import vn.meetmate.task.repository.TaskSearchRepository;
import vn.meetmate.task.service.TaskQueryService;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Service
public class TaskQueryServiceImpl implements TaskQueryService {
    /** Trạng thái lọc được (StatusFilter): SUGGESTED, REJECTED xem qua /tasks/suggestions. */
    private static final Set<TaskStatus> LISTABLE =
            EnumSet.of(TaskStatus.OPEN, TaskStatus.IN_PROGRESS, TaskStatus.DONE, TaskStatus.CANCELLED);
    private static final Set<TaskStatus> ACTIVE = EnumSet.of(TaskStatus.OPEN, TaskStatus.IN_PROGRESS);
    /** Việc hiện trong bảng công việc của biên bản xuất (task-service-openapi.yaml, /internal/tasks). */
    private static final Set<TaskStatus> IN_MINUTES =
            EnumSet.of(TaskStatus.OPEN, TaskStatus.IN_PROGRESS, TaskStatus.DONE);
    private static final Set<TaskStatus> FOR_EXTRACTION = EnumSet.of(TaskStatus.OPEN, TaskStatus.IN_PROGRESS,
            TaskStatus.DONE, TaskStatus.REJECTED, TaskStatus.CANCELLED);
    private static final List<TaskSearch.Order> BY_DUE_DATE =
            List.of(new TaskSearch.Order(TaskSearch.SortField.DUE_AT, true));

    private final TaskRepository tasks;
    private final TaskHistoryRepository history;
    private final TaskSearchRepository search;
    private final TeamClient teamClient;
    private final TaskViewAssembler views;
    private final Clock clock;

    public TaskQueryServiceImpl(TaskRepository tasks, TaskHistoryRepository history, TaskSearchRepository search,
                                TeamClient teamClient, TaskViewAssembler views, Clock clock) {
        this.tasks = tasks;
        this.history = history;
        this.search = search;
        this.teamClient = teamClient;
        this.views = views;
        this.clock = clock;
    }

    @Override
    public TaskDetailResponse get(Actor actor, UUID taskId) {
        TaskAccess access = visible(actor, taskId);
        return views.detail(actor, access.task(), access.manager());
    }

    @Override
    public List<TaskHistoryResponse> history(Actor actor, UUID taskId) {
        visible(actor, taskId);
        return views.history(history.findByTaskIdOrderByChangedAtDescIdDesc(taskId));
    }

    @Override
    public TaskPageResponse listMine(Actor actor, List<TaskStatus> statuses, UUID teamId, TaskSearch.Due due,
                                     int page, int size) {
        // Việc người dùng đang phụ trách; rời nhóm thì NEN-TASK-01 đã bỏ người phụ trách nên không cần hỏi team-service.
        TaskSearch query = new TaskSearch(teamId, actor.userId(), false, null, statusesOr(statuses, ACTIVE), due, null,
                null, clock.instant(), BY_DUE_DATE, page, size);
        return page(search.search(query), page, size);
    }

    /** NEN-TASK-02: bên gọi là meeting-service, quyền xem biên bản đã kiểm ở đó. */
    @Override
    public List<TaskSummaryResponse> meetingTasks(UUID meetingId) {
        return views.summaries(tasks.findByMeetingIdAndStatusInOrderByCreatedAtAscIdAsc(meetingId, IN_MINUTES));
    }

    @Override
    public List<ExtractionTaskResponse> extractionTasks(UUID meetingId) {
        return tasks.findByMeetingIdAndStatusInOrderByCreatedAtAscIdAsc(meetingId, FOR_EXTRACTION).stream()
                .map(task -> new ExtractionTaskResponse(task.getTitle(), task.getStatus()))
                .toList();
    }

    @Override
    public TaskPageResponse listTeam(Actor actor, TeamFilter filter, List<String> sort, int page, int size) {
        if (filter.unassigned() && filter.assigneeId() != null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "assigneeId and unassigned cannot be combined");
        }
        List<TaskSearch.Order> orders = parseSort(sort);
        teamClient.findMember(filter.teamId(), actor.userId())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Team not found"));
        TaskSearch query = new TaskSearch(filter.teamId(), filter.assigneeId(), filter.unassigned(),
                filter.meetingId(), statusesOr(filter.statuses(), LISTABLE), filter.due(), filter.priority(),
                filter.query(), clock.instant(), orders, page, size);
        return page(search.search(query), page, size);
    }

    /** Việc người gọi được xem; không có thì NOT_FOUND để không lộ việc của nhóm khác. */
    private TaskAccess visible(Actor actor, UUID taskId) {
        var task = tasks.findById(taskId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Task not found"));
        TaskAccess access = teamClient.findMember(task.getTeamId(), actor.userId())
                .map(member -> TaskAccess.of(actor, task, member))
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Task not found"));
        if (!access.canView()) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Task not found");
        }
        return access;
    }

    private static Set<TaskStatus> statusesOr(List<TaskStatus> requested, Set<TaskStatus> fallback) {
        if (requested == null || requested.isEmpty()) {
            return fallback;
        }
        Set<TaskStatus> statuses = EnumSet.copyOf(requested);
        if (!LISTABLE.containsAll(statuses)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "status: must be one of OPEN, IN_PROGRESS, DONE, CANCELLED");
        }
        return statuses;
    }

    /** sort=field,asc|desc (docs/api/README.md, mục "Phân trang"); bỏ trống là theo hạn tăng dần. */
    static List<TaskSearch.Order> parseSort(List<String> sort) {
        if (sort == null || sort.isEmpty()) {
            return BY_DUE_DATE;
        }
        List<TaskSearch.Order> orders = new ArrayList<>();
        for (String value : sort) {
            String[] parts = value.split(",", -1);
            if (parts.length > 2) {
                throw invalidSort();
            }
            TaskSearch.SortField field = Arrays.stream(TaskSearch.SortField.values())
                    .filter(candidate -> candidate.param().equals(parts[0].strip()))
                    .findFirst().orElseThrow(TaskQueryServiceImpl::invalidSort);
            boolean ascending = true;
            if (parts.length == 2) {
                String direction = parts[1].strip().toLowerCase(Locale.ROOT);
                if (!direction.equals("asc") && !direction.equals("desc")) {
                    throw invalidSort();
                }
                ascending = direction.equals("asc");
            }
            orders.add(new TaskSearch.Order(field, ascending));
        }
        return orders;
    }

    private static BusinessException invalidSort() {
        return new BusinessException(ErrorCode.VALIDATION_ERROR,
                "sort: must be dueAt, createdAt, priority or updatedAt with optional ,asc or ,desc");
    }

    private TaskPageResponse page(TaskSearch.Result result, int page, int size) {
        int totalPages = (int) ((result.totalElements() + size - 1) / size);
        return new TaskPageResponse(views.summaries(result.content()),
                new TaskPageResponse.PageMeta(size, page, result.totalElements(), totalPages));
    }
}
