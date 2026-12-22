package vn.meetmate.task.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import vn.meetmate.task.client.MeetingClient;
import vn.meetmate.task.client.TeamClient;
import vn.meetmate.task.client.UserDirectory;
import vn.meetmate.task.common.Actor;
import vn.meetmate.task.common.BusinessRole;
import vn.meetmate.task.common.ErrorCode;
import vn.meetmate.task.common.HistoryKind;
import vn.meetmate.task.common.Priority;
import vn.meetmate.task.common.TaskOrigin;
import vn.meetmate.task.common.TaskStatus;
import vn.meetmate.task.dto.request.ReviewSuggestionsRequest;
import vn.meetmate.task.dto.request.ReviewSuggestionsRequest.Action;
import vn.meetmate.task.dto.request.ReviewSuggestionsRequest.Decision;
import vn.meetmate.task.dto.request.SuggestionEdits;
import vn.meetmate.task.dto.response.ReviewSuggestionsResponse;
import vn.meetmate.task.dto.response.ReviewSuggestionsResponse.Outcome;
import vn.meetmate.task.dto.response.SuggestionListResponse;
import vn.meetmate.task.entity.Task;
import vn.meetmate.task.entity.TaskHistory;
import vn.meetmate.task.exception.BusinessException;
import vn.meetmate.task.messaging.KafkaTopics;
import vn.meetmate.task.messaging.OutboxWriter;
import vn.meetmate.task.repository.TaskHistoryRepository;
import vn.meetmate.task.repository.TaskRepository;
import vn.meetmate.task.repository.TaskSourceRepository;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** DUY-20: UC-TASK-02 xem và duyệt việc gợi ý. */
class SuggestionServiceImplTest {
    private static final UUID TEAM = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    private static final UUID MEETING = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    private static final UUID LAN = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID MINH = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID OWNER = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final UUID LEFT = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final UUID OUTSIDER = UUID.fromString("55555555-5555-4555-8555-555555555555");
    private static final Actor HOST = new Actor(LAN, BusinessRole.USER, null);
    private static final Instant NOW = Instant.parse("2026-12-15T05:00:00Z");

    private final TaskRepository tasks = mock(TaskRepository.class);
    private final TaskHistoryRepository history = mock(TaskHistoryRepository.class);
    private final TeamClient teamClient = mock(TeamClient.class);
    private final MeetingClient meetingClient = mock(MeetingClient.class);
    private final UserDirectory users = mock(UserDirectory.class);
    private final OutboxWriter outbox = mock(OutboxWriter.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final Map<UUID, Task> store = new HashMap<>();
    private SuggestionServiceImpl service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(tasks.findById(any())).thenAnswer(call -> Optional.ofNullable(store.get(call.<UUID>getArgument(0))));
        when(tasks.findAllById(any())).thenAnswer(call -> ((Collection<UUID>) call.getArgument(0)).stream()
                .map(store::get).filter(java.util.Objects::nonNull).toList());
        when(tasks.saveAndFlush(any())).thenAnswer(call -> {
            Task task = call.getArgument(0);
            task.setVersion(task.getVersion() + 1);
            return task;
        });
        when(teamClient.findMember(TEAM, LAN)).thenReturn(Optional.of(member(LAN, "MEMBER")));
        when(teamClient.findMember(TEAM, MINH)).thenReturn(Optional.of(member(MINH, "MEMBER")));
        when(teamClient.findMember(TEAM, OWNER)).thenReturn(Optional.of(member(OWNER, "OWNER")));
        when(teamClient.findMember(TEAM, LEFT)).thenReturn(Optional.empty());
        when(teamClient.findMember(TEAM, OUTSIDER)).thenReturn(Optional.empty());
        when(meetingClient.getMeeting(MEETING)).thenReturn(new MeetingClient.InternalMeeting(MEETING, TEAM,
                "Họp sprint 3", "ENDED", LAN, NOW));
        when(users.profiles(anyCollection())).thenReturn(Map.of());
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        service = new SuggestionServiceImpl(tasks, history, teamClient, meetingClient,
                new TaskViewAssembler(mock(TaskSourceRepository.class), users, clock), outbox, clock, transactions);
    }

    // Xem danh sách

    @Test
    void hostSeesMeetingSuggestionsWithPendingCount() {
        Task pending = suggestion(MINH);
        Task rejected = suggestion(null);
        rejected.setStatus(TaskStatus.REJECTED);
        when(tasks.findByMeetingIdAndStatusInOrderByCreatedAtAscIdAsc(eq(MEETING), anyCollection()))
                .thenReturn(List.of(pending, rejected));

        SuggestionListResponse result = service.list(HOST, MEETING, null, true);

        assertThat(result.pendingCount()).isEqualTo(1);
        assertThat(result.items()).hasSize(2);
        assertThat(result.items().getFirst().permissions().canReview()).isTrue();
        assertThat(result.items().getFirst().aiExtracted()).isTrue();
    }

    @Test
    void meetingSuggestionsNeedHostOrOwner() {
        when(tasks.findByMeetingIdAndStatusInOrderByCreatedAtAscIdAsc(eq(MEETING), anyCollection()))
                .thenReturn(List.of());

        assertThat(service.list(actor(OWNER), MEETING, null, false).items()).isEmpty();
        assertCode(() -> service.list(actor(MINH), MEETING, null, false), ErrorCode.FORBIDDEN);
        assertCode(() -> service.list(actor(OUTSIDER), MEETING, null, false), ErrorCode.NOT_FOUND);
        assertCode(() -> service.list(HOST, MEETING, UUID.randomUUID(), false), ErrorCode.NOT_FOUND);
        assertCode(() -> service.list(HOST, null, null, false), ErrorCode.VALIDATION_ERROR);
    }

    @Test
    void teamTabShowsAllForOwnerAndOwnMeetingsForMembers() {
        service.list(actor(OWNER), null, TEAM, false);
        service.list(actor(MINH), null, TEAM, false);

        verify(tasks).findByTeamIdAndStatusInOrderByMeetingStartedAtDescCreatedAtAscIdAsc(eq(TEAM), anyCollection());
        verify(tasks).findByTeamIdAndMeetingHostIdAndStatusInOrderByMeetingStartedAtDescCreatedAtAscIdAsc(eq(TEAM),
                eq(MINH), anyCollection());
        assertCode(() -> service.list(actor(OUTSIDER), null, TEAM, false), ErrorCode.NOT_FOUND);
    }


    /** Phó nhóm và thư ký duyệt việc như trưởng nhóm (BR-TASK-05). */
    @Test
    void deputyAndSecretaryReviewLikeTheOwner() {
        for (String role : List.of("DEPUTY", "SECRETARY")) {
            when(teamClient.findMember(TEAM, MINH)).thenReturn(Optional.of(member(MINH, role)));
            Task task = suggestion(null);

            assertThat(service.list(actor(MINH), MEETING, null, false).items()).isEmpty();
            assertThat(service.review(actor(MINH), request(new Decision(task.getId(), Action.REJECT, 0L, null))).results())
                    .extracting(ReviewSuggestionsResponse.Result::outcome).containsExactly(Outcome.REJECTED);
        }
    }

    @Test
    void hostWhoLeftTheTeamNoLongerSeesOrReviews() {
        Task task = suggestion(null);
        when(teamClient.findMember(TEAM, LAN)).thenReturn(Optional.empty());

        assertCode(() -> service.list(HOST, MEETING, null, false), ErrorCode.NOT_FOUND);
        ReviewSuggestionsResponse result = service.review(HOST, request(new Decision(task.getId(), Action.REJECT, 0L,
                null)));
        assertThat(result.results().getFirst().errorCode()).isEqualTo("NOT_FOUND");
        assertThat(task.getStatus()).isEqualTo(TaskStatus.SUGGESTED);
    }

    // Duyệt

    @Test
    @SuppressWarnings("unchecked")
    void acceptWithEditsOpensTaskAndEmitsEvents() {
        Task task = suggestion(null);
        SuggestionEdits edits = new SuggestionEdits();
        edits.setTitle("Hoàn thiện SCR-13");
        edits.setAssigneeId(MINH);
        edits.setPriority(Priority.LOW);

        ReviewSuggestionsResponse result = service.review(HOST, request(new Decision(task.getId(), Action.ACCEPT,
                0L, edits)));

        assertThat(result.results()).singleElement().satisfies(item -> {
            assertThat(item.outcome()).isEqualTo(Outcome.ACCEPTED);
            assertThat(item.errorCode()).isNull();
            assertThat(item.task().status()).isEqualTo(TaskStatus.OPEN);
            assertThat(item.task().version()).isEqualTo(1);
        });
        assertThat(task.getTitle()).isEqualTo("Hoàn thiện SCR-13");
        assertThat(task.getReviewedBy()).isEqualTo(LAN);
        assertThat(task.getReviewedAt()).isEqualTo(NOW);
        // Mô tả, hạn không gửi trong edits thì giữ nguyên.
        assertThat(task.getDescription()).isEqualTo("Thêm nút phát hành");

        ArgumentCaptor<TaskHistory> entries = ArgumentCaptor.forClass(TaskHistory.class);
        verify(history, org.mockito.Mockito.times(4)).save(entries.capture());
        assertThat(entries.getAllValues()).extracting(TaskHistory::getField)
                .containsExactly("title", "assigneeId", "priority", "status");
        assertThat(entries.getAllValues().getLast().getKind()).isEqualTo(HistoryKind.STATUS_CHANGED);
        assertThat(entries.getAllValues().getLast().getNewValue()).isEqualTo("OPEN");

        ArgumentCaptor<Map<String, Object>> status = ArgumentCaptor.forClass(Map.class);
        verify(outbox).append(eq(KafkaTopics.TASK_STATUS_CHANGED), eq(task.getId()), eq(NOW), status.capture());
        assertThat(status.getValue()).containsEntry("fromStatus", "SUGGESTED").containsEntry("toStatus", "OPEN")
                .containsEntry("changedBy", LAN).containsEntry("taskVersion", 1L).containsEntry("createdBy", null);
        ArgumentCaptor<Map<String, Object>> assigned = ArgumentCaptor.forClass(Map.class);
        verify(outbox).append(eq(KafkaTopics.TASK_ASSIGNED), eq(task.getId()), eq(NOW), assigned.capture());
        assertThat(assigned.getValue()).containsEntry("assigneeId", MINH).containsEntry("previousAssigneeId", null)
                .containsEntry("assignedBy", LAN).containsEntry("reason", "REVIEW_ACCEPTED")
                .containsEntry("meetingHostId", LAN);
    }

    @Test
    void rejectAndUnassignedAcceptEmitOnlyStatusChanged() {
        Task rejected = suggestion(MINH);
        Task unassigned = suggestion(null);

        ReviewSuggestionsResponse result = service.review(actor(OWNER), request(
                new Decision(rejected.getId(), Action.REJECT, 0L, null),
                new Decision(unassigned.getId(), Action.ACCEPT, 0L, null)));

        assertThat(result.results()).extracting(ReviewSuggestionsResponse.Result::outcome)
                .containsExactly(Outcome.REJECTED, Outcome.ACCEPTED);
        assertThat(rejected.getStatus()).isEqualTo(TaskStatus.REJECTED);
        assertThat(unassigned.getStatus()).isEqualTo(TaskStatus.OPEN);
        verify(outbox, org.mockito.Mockito.times(2)).append(eq(KafkaTopics.TASK_STATUS_CHANGED), any(), any(), any());
        verify(outbox, never()).append(eq(KafkaTopics.TASK_ASSIGNED), any(), any(), any());
    }

    @Test
    void eachFailureStaysOnItsOwnTask() {
        Task left = suggestion(LEFT);
        Task reviewed = suggestion(null);
        reviewed.setStatus(TaskStatus.OPEN);
        Task stale = suggestion(null);
        stale.setVersion(3L);
        Task rejectWithEdits = suggestion(null);
        Task ok = suggestion(MINH);
        UUID missing = UUID.randomUUID();

        ReviewSuggestionsResponse result = service.review(HOST, request(
                new Decision(left.getId(), Action.ACCEPT, 0L, null),
                new Decision(reviewed.getId(), Action.ACCEPT, 0L, null),
                new Decision(stale.getId(), Action.REJECT, 0L, null),
                new Decision(rejectWithEdits.getId(), Action.REJECT, 0L, new SuggestionEdits()),
                new Decision(missing, Action.ACCEPT, 0L, null),
                new Decision(ok.getId(), Action.ACCEPT, 0L, null)));

        assertThat(result.results()).extracting(ReviewSuggestionsResponse.Result::errorCode).containsExactly(
                "ASSIGNEE_NOT_TEAM_MEMBER", "INVALID_STATE", "CONCURRENT_UPDATE", "VALIDATION_ERROR", "NOT_FOUND",
                null);
        assertThat(result.results().get(4).task()).isNull();
        assertThat(result.results().getFirst().task().status()).isEqualTo(TaskStatus.SUGGESTED);
        assertThat(ok.getStatus()).isEqualTo(TaskStatus.OPEN);
        assertThat(left.getStatus()).isEqualTo(TaskStatus.SUGGESTED);
    }

    @Test
    void optimisticLockConflictIsReportedPerTask() {
        Task task = suggestion(null);
        doThrow(new ObjectOptimisticLockingFailureException(Task.class, task.getId())).when(tasks).saveAndFlush(any());

        ReviewSuggestionsResponse result = service.review(HOST, request(new Decision(task.getId(), Action.REJECT, 0L,
                null)));

        assertThat(result.results().getFirst().errorCode()).isEqualTo("CONCURRENT_UPDATE");
    }

    @Test
    void memberWhoIsNotHostIsForbiddenAndOutsiderSeesNotFound() {
        Task task = suggestion(null);

        assertCode(() -> service.review(actor(MINH), request(new Decision(task.getId(), Action.REJECT, 0L, null))),
                ErrorCode.FORBIDDEN);
        ReviewSuggestionsResponse outsider = service.review(actor(OUTSIDER), request(
                new Decision(task.getId(), Action.REJECT, 0L, null)));
        assertThat(outsider.results().getFirst().errorCode()).isEqualTo("NOT_FOUND");
        assertThat(task.getStatus()).isEqualTo(TaskStatus.SUGGESTED);
        verifyNoInteractions(outbox);
    }

    @Test
    void teamOutageStopsBeforeAnyWrite() {
        Task task = suggestion(MINH);
        when(teamClient.findMember(TEAM, MINH)).thenThrow(
                new BusinessException(ErrorCode.TEAM_SERVICE_UNAVAILABLE, "Team service unavailable"));

        assertCode(() -> service.review(HOST, request(new Decision(task.getId(), Action.ACCEPT, 0L, null))),
                ErrorCode.TEAM_SERVICE_UNAVAILABLE);
        verify(tasks, never()).saveAndFlush(any());
    }

    @Test
    void editsCanClearAssigneeAndJsonDistinguishesAbsentFromNull() throws Exception {
        ObjectMapper json = new ObjectMapper().findAndRegisterModules();
        SuggestionEdits cleared = json.readValue("{\"assigneeId\":null}", SuggestionEdits.class);
        SuggestionEdits untouched = json.readValue("{\"title\":\"Tiêu đề mới\"}", SuggestionEdits.class);
        assertThat(cleared.isAssigneeIdSet()).isTrue();
        assertThat(untouched.isAssigneeIdSet()).isFalse();

        Task task = suggestion(MINH);
        service.review(HOST, request(new Decision(task.getId(), Action.ACCEPT, 0L, cleared)));

        assertThat(task.getAssigneeId()).isNull();
        verify(outbox, never()).append(eq(KafkaTopics.TASK_ASSIGNED), any(), any(), any());
    }

    private Task suggestion(UUID assignee) {
        Task task = new Task();
        task.setId(UUID.randomUUID());
        task.setTeamId(TEAM);
        task.setTeamName("Nhóm đồ án MeetMate");
        task.setTitle("Hoàn thiện màn hình biên bản");
        task.setDescription("Thêm nút phát hành");
        task.setStatus(TaskStatus.SUGGESTED);
        task.setPriority(Priority.HIGH);
        task.setAssigneeId(assignee);
        task.setOrigin(TaskOrigin.AI);
        task.setMeeting(MEETING, "Họp sprint 3", NOW.minusSeconds(7200), LAN);
        task.setAiGeneration(1);
        task.setAiItemKey("item-" + store.size());
        task.setVersion(0L);
        store.put(task.getId(), task);
        return task;
    }

    private static ReviewSuggestionsRequest request(Decision... decisions) {
        return new ReviewSuggestionsRequest(List.of(decisions));
    }

    private static Actor actor(UUID userId) {
        return new Actor(userId, BusinessRole.USER, null);
    }

    private static TeamClient.InternalMember member(UUID userId, String role) {
        return new TeamClient.InternalMember(TEAM, userId, role, "Tên");
    }

    private static void assertCode(Runnable call, ErrorCode code) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(code));
    }
}
