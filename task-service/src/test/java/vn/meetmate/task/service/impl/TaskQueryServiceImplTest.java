package vn.meetmate.task.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import vn.meetmate.task.client.TeamClient;
import vn.meetmate.task.client.UserDirectory;
import vn.meetmate.task.common.Actor;
import vn.meetmate.task.common.BusinessRole;
import vn.meetmate.task.common.ErrorCode;
import vn.meetmate.task.common.Priority;
import vn.meetmate.task.common.TaskOrigin;
import vn.meetmate.task.common.TaskStatus;
import vn.meetmate.task.dto.response.TaskHistoryResponse;
import vn.meetmate.task.dto.response.TaskPageResponse;
import vn.meetmate.task.entity.Task;
import vn.meetmate.task.entity.TaskHistory;
import vn.meetmate.task.exception.BusinessException;
import vn.meetmate.task.repository.TaskHistoryRepository;
import vn.meetmate.task.repository.TaskRepository;
import vn.meetmate.task.repository.TaskSearch;
import vn.meetmate.task.repository.TaskSearchRepository;
import vn.meetmate.task.repository.TaskSourceRepository;
import vn.meetmate.task.service.TaskQueryService.TeamFilter;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** DUY-24, DUY-25: quyền xem, mặc định lọc và sort, phân trang. */
class TaskQueryServiceImplTest {
    private static final UUID TEAM = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    private static final UUID LAN = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID MINH = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID OWNER = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final UUID OUTSIDER = UUID.fromString("55555555-5555-4555-8555-555555555555");
    private static final Instant NOW = Instant.parse("2026-12-15T05:00:00Z");

    private final TaskRepository tasks = mock(TaskRepository.class);
    private final TaskHistoryRepository history = mock(TaskHistoryRepository.class);
    private final TaskSearchRepository search = mock(TaskSearchRepository.class);
    private final TeamClient teamClient = mock(TeamClient.class);
    private final UserDirectory users = mock(UserDirectory.class);
    private TaskQueryServiceImpl service;
    private Task task;

    @BeforeEach
    void setUp() {
        task = new Task();
        task.setId(UUID.randomUUID());
        task.setTeamId(TEAM);
        task.setTeamName("Nhóm đồ án");
        task.setTitle("Sửa lỗi đăng nhập");
        task.setStatus(TaskStatus.OPEN);
        task.setPriority(Priority.HIGH);
        task.setAssigneeId(MINH);
        task.setDueAt(NOW.minusSeconds(3600));
        task.setOrigin(TaskOrigin.MANUAL);
        task.setCreatedBy(LAN);
        task.setVersion(2L);
        when(tasks.findById(task.getId())).thenReturn(Optional.of(task));
        when(teamClient.findMember(TEAM, MINH)).thenReturn(Optional.of(member(MINH, "MEMBER")));
        when(teamClient.findMember(TEAM, OWNER)).thenReturn(Optional.of(member(OWNER, "OWNER")));
        when(teamClient.findMember(TEAM, OUTSIDER)).thenReturn(Optional.empty());
        when(users.profiles(anyCollection())).thenReturn(Map.of(MINH, new UserDirectory.Profile(MINH, "Minh", null)));
        when(search.search(any())).thenReturn(new TaskSearch.Result(List.of(task), 41));
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        service = new TaskQueryServiceImpl(tasks, history, search, teamClient,
                new TaskViewAssembler(mock(TaskSourceRepository.class), users, clock), clock);
    }

    @Test
    void membersSeeTaskButOutsidersAndHiddenSuggestionsAreNotFound() {
        assertThat(service.get(actor(MINH), task.getId()).permissions().canChangeStatus()).isTrue();
        assertThat(service.get(actor(MINH), task.getId()).overdue()).isTrue();
        assertCode(() -> service.get(actor(OUTSIDER), task.getId()), ErrorCode.NOT_FOUND);
        assertCode(() -> service.get(actor(MINH), UUID.randomUUID()), ErrorCode.NOT_FOUND);

        task.setStatus(TaskStatus.REJECTED);
        assertCode(() -> service.history(actor(MINH), task.getId()), ErrorCode.NOT_FOUND);
        assertThat(service.get(actor(OWNER), task.getId()).status()).isEqualTo(TaskStatus.REJECTED);
    }

    @Test
    void historyKeepsRepositoryOrderWithNames() {
        when(history.findByTaskIdOrderByChangedAtDescIdDesc(task.getId())).thenReturn(List.of(
                TaskHistory.note(task.getId(), "Đã xong 50%", MINH, NOW),
                TaskHistory.created(task.getId(), null, NOW.minusSeconds(60))));

        List<TaskHistoryResponse> entries = service.history(actor(MINH), task.getId());

        assertThat(entries).extracting(TaskHistoryResponse::note).containsExactly("Đã xong 50%", null);
        assertThat(entries.getFirst().changedBy().displayName()).isEqualTo("Minh");
        assertThat(entries.getLast().changedBy()).isNull();
    }

    @Test
    void mineDefaultsToActiveTasksByDueDateWithoutCallingTeamService() {
        TaskPageResponse page = service.listMine(actor(MINH), null, null, null, 2, 20);

        ArgumentCaptor<TaskSearch> query = ArgumentCaptor.forClass(TaskSearch.class);
        verify(search).search(query.capture());
        assertThat(query.getValue().assigneeId()).isEqualTo(MINH);
        assertThat(query.getValue().statuses()).containsExactlyInAnyOrder(TaskStatus.OPEN, TaskStatus.IN_PROGRESS);
        assertThat(query.getValue().orders()).containsExactly(
                new TaskSearch.Order(TaskSearch.SortField.DUE_AT, true));
        assertThat(query.getValue().now()).isEqualTo(NOW);
        assertThat(page.page()).isEqualTo(new TaskPageResponse.PageMeta(20, 2, 41, 3));
        assertThat(page.content()).singleElement().satisfies(summary -> {
            assertThat(summary.assignee().displayName()).isEqualTo("Minh");
            assertThat(summary.overdue()).isTrue();
            assertThat(summary.aiExtracted()).isFalse();
        });
        verifyNoInteractions(teamClient);
    }

    @Test
    void teamListNeedsMembershipAndValidFilters() {
        service.listTeam(actor(MINH), filter(List.of(TaskStatus.DONE), null, false),
                List.of("priority,desc", "createdAt"), 0, 20);
        ArgumentCaptor<TaskSearch> query = ArgumentCaptor.forClass(TaskSearch.class);
        verify(search).search(query.capture());
        assertThat(query.getValue().teamId()).isEqualTo(TEAM);
        assertThat(query.getValue().statuses()).containsExactly(TaskStatus.DONE);
        assertThat(query.getValue().orders()).containsExactly(
                new TaskSearch.Order(TaskSearch.SortField.PRIORITY, false),
                new TaskSearch.Order(TaskSearch.SortField.CREATED_AT, true));

        assertCode(() -> service.listTeam(actor(OUTSIDER), filter(null, null, false), List.of(), 0, 20),
                ErrorCode.NOT_FOUND);
        assertCode(() -> service.listTeam(actor(MINH), filter(List.of(TaskStatus.SUGGESTED), null, false),
                List.of(), 0, 20), ErrorCode.VALIDATION_ERROR);
        assertCode(() -> service.listTeam(actor(MINH), filter(null, MINH, true), List.of(), 0, 20),
                ErrorCode.VALIDATION_ERROR);
        for (String sort : List.of("title", "dueAt,up", "dueAt,asc,extra")) {
            assertCode(() -> service.listTeam(actor(MINH), filter(null, null, false), List.of(sort), 0, 20),
                    ErrorCode.VALIDATION_ERROR);
        }
    }

    @Test
    void reextractionIncludesRejectedAndCancelledButMinutesDoNot() {
        UUID meeting = UUID.randomUUID();
        var processed = Set.of(TaskStatus.OPEN, TaskStatus.IN_PROGRESS, TaskStatus.DONE, TaskStatus.REJECTED,
                TaskStatus.CANCELLED);
        when(tasks.findByMeetingIdAndStatusInOrderByCreatedAtAscIdAsc(meeting, processed)).thenReturn(List.of(task));
        assertThat(service.extractionTasks(meeting)).singleElement().satisfies(item -> {
            assertThat(item.title()).isEqualTo(task.getTitle());
            assertThat(item.status()).isEqualTo(task.getStatus());
        });
        verifyNoInteractions(users, teamClient);
        service.meetingTasks(meeting);
        verify(tasks).findByMeetingIdAndStatusInOrderByCreatedAtAscIdAsc(meeting,
                Set.of(TaskStatus.OPEN, TaskStatus.IN_PROGRESS, TaskStatus.DONE));
    }

    @Test
    void teamListDefaultsToEveryListableStatus() {
        service.listTeam(actor(MINH), filter(null, null, false), List.of(), 0, 20);

        ArgumentCaptor<TaskSearch> query = ArgumentCaptor.forClass(TaskSearch.class);
        verify(search).search(query.capture());
        assertThat(query.getValue().statuses()).containsExactlyInAnyOrder(TaskStatus.OPEN, TaskStatus.IN_PROGRESS,
                TaskStatus.DONE, TaskStatus.CANCELLED);
    }

    private static TeamFilter filter(List<TaskStatus> statuses, UUID assigneeId, boolean unassigned) {
        return new TeamFilter(TEAM, statuses, assigneeId, unassigned, null, null, null, null);
    }

    private static TeamClient.InternalMember member(UUID userId, String role) {
        return new TeamClient.InternalMember(TEAM, userId, role, "Tên");
    }

    private static Actor actor(UUID userId) {
        return new Actor(userId, BusinessRole.USER, null);
    }

    private static void assertCode(Runnable call, ErrorCode code) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(code));
    }
}
