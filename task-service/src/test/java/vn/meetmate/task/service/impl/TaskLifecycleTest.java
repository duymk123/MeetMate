package vn.meetmate.task.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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
import vn.meetmate.task.dto.request.AddNoteRequest;
import vn.meetmate.task.dto.request.TransitionRequest;
import vn.meetmate.task.dto.request.UpdateTaskRequest;
import vn.meetmate.task.dto.response.TaskDetailResponse;
import vn.meetmate.task.dto.response.TaskHistoryResponse;
import vn.meetmate.task.entity.Task;
import vn.meetmate.task.entity.TaskHistory;
import vn.meetmate.task.exception.BusinessException;
import vn.meetmate.task.messaging.KafkaTopics;
import vn.meetmate.task.messaging.OutboxWriter;
import vn.meetmate.task.repository.TaskHistoryRepository;
import vn.meetmate.task.repository.TaskRepository;
import vn.meetmate.task.repository.TaskSourceRepository;
import vn.meetmate.task.service.TaskService.Transition;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** DUY-22, DUY-23: UC-TASK-04 sửa việc, UC-TASK-05 chuyển trạng thái và ghi chú. */
class TaskLifecycleTest {
    private static final UUID TEAM = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    private static final UUID MEETING = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    private static final UUID LAN = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID MINH = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID TUAN = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final UUID OWNER = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final UUID OUTSIDER = UUID.fromString("55555555-5555-4555-8555-555555555555");
    private static final Instant NOW = Instant.parse("2026-12-15T05:00:00Z");
    private static final Instant DUE = Instant.parse("2026-12-18T10:00:00Z");

    private final TaskRepository tasks = mock(TaskRepository.class);
    private final TaskHistoryRepository history = mock(TaskHistoryRepository.class);
    private final TeamClient teamClient = mock(TeamClient.class);
    private final UserDirectory users = mock(UserDirectory.class);
    private final OutboxWriter outbox = mock(OutboxWriter.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private TaskServiceImpl service;
    private Task task;

    @BeforeEach
    void setUp() {
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(tasks.findById(any())).thenAnswer(call -> call.getArgument(0).equals(task.getId())
                ? Optional.of(task) : Optional.empty());
        when(tasks.saveAndFlush(any())).thenAnswer(call -> {
            Task saved = call.getArgument(0);
            saved.setVersion(saved.getVersion() + 1);
            return saved;
        });
        when(history.save(any())).thenAnswer(call -> call.getArgument(0));
        for (UUID member : new UUID[]{LAN, MINH, TUAN}) {
            when(teamClient.findMember(TEAM, member)).thenReturn(Optional.of(
                    new TeamClient.InternalMember(TEAM, member, "MEMBER", "Tên")));
        }
        when(teamClient.findMember(TEAM, OWNER)).thenReturn(Optional.of(
                new TeamClient.InternalMember(TEAM, OWNER, "OWNER", "Chủ nhóm")));
        when(teamClient.findMember(TEAM, OUTSIDER)).thenReturn(Optional.empty());
        when(users.profiles(anyCollection())).thenReturn(Map.of(MINH, new UserDirectory.Profile(MINH, "Minh", null)));
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        service = new TaskServiceImpl(tasks, history, teamClient, mock(MeetingClient.class),
                new TaskViewAssembler(mock(TaskSourceRepository.class), users, clock), outbox,
                new ObjectMapper().findAndRegisterModules(), clock, transactions);
        task = manualTask(TaskStatus.OPEN, MINH);
    }

    // UC-TASK-04

    @Test
    @SuppressWarnings("unchecked")
    void reassignAndChangeDueResetsRemindersAndEmitsAssigned() {
        task.setDueSoonNotifiedAt(NOW.minusSeconds(60));
        task.setOverdueNotifiedAt(NOW.minusSeconds(30));
        UpdateTaskRequest request = update(3L);
        request.setAssigneeId(TUAN);
        request.setDueAt(DUE.plusSeconds(86_400));
        request.setTitle(task.getTitle());

        TaskDetailResponse result = service.update(actor(LAN), task.getId(), request);

        assertThat(result.version()).isEqualTo(4);
        assertThat(task.getAssigneeId()).isEqualTo(TUAN);
        assertThat(task.getDueSoonNotifiedAt()).isNull();
        assertThat(task.getOverdueNotifiedAt()).isNull();
        ArgumentCaptor<TaskHistory> entries = ArgumentCaptor.forClass(TaskHistory.class);
        verify(history, times(2)).save(entries.capture());
        assertThat(entries.getAllValues()).extracting(TaskHistory::getField).containsExactly("assigneeId", "dueAt");
        assertThat(entries.getAllValues().getFirst().getOldValue()).isEqualTo(MINH.toString());
        ArgumentCaptor<Map<String, Object>> payload = ArgumentCaptor.forClass(Map.class);
        verify(outbox).append(eq(KafkaTopics.TASK_ASSIGNED), eq(task.getId()), eq(NOW), payload.capture());
        assertThat(payload.getValue()).containsEntry("assigneeId", TUAN).containsEntry("previousAssigneeId", MINH)
                .containsEntry("assignedBy", LAN).containsEntry("reason", "REASSIGNED")
                .containsEntry("taskVersion", 4L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void clearingAssigneeIsAllowedAndEmitsAssignedWithNull() {
        UpdateTaskRequest request = update(3L);
        request.setAssigneeId(null);

        service.update(actor(OWNER), task.getId(), request);

        assertThat(task.getAssigneeId()).isNull();
        ArgumentCaptor<Map<String, Object>> payload = ArgumentCaptor.forClass(Map.class);
        verify(outbox).append(eq(KafkaTopics.TASK_ASSIGNED), any(), any(), payload.capture());
        assertThat(payload.getValue()).containsEntry("assigneeId", null).containsEntry("previousAssigneeId", MINH);
    }

    @Test
    void editWithoutAssigneeChangeEmitsNothingAndNoOpKeepsVersion() {
        UpdateTaskRequest request = update(3L);
        request.setPriority(Priority.HIGH);
        service.update(actor(LAN), task.getId(), request);
        verifyNoInteractions(outbox);
        assertThat(task.getVersion()).isEqualTo(4L);

        UpdateTaskRequest same = update(4L);
        same.setPriority(Priority.HIGH);
        service.update(actor(LAN), task.getId(), same);
        assertThat(task.getVersion()).isEqualTo(4L);
        verify(tasks, times(1)).saveAndFlush(any());
    }

    @Test
    void updateRejectsWrongRoleStateVersionAndAssignee() {
        assertCode(() -> service.update(actor(MINH), task.getId(), update(3L)), ErrorCode.FORBIDDEN);
        assertCode(() -> service.update(actor(OUTSIDER), task.getId(), update(3L)), ErrorCode.NOT_FOUND);
        assertCode(() -> service.update(actor(LAN), task.getId(), update(2L)), ErrorCode.CONCURRENT_UPDATE);
        UpdateTaskRequest outsider = update(3L);
        outsider.setAssigneeId(OUTSIDER);
        assertCode(() -> service.update(actor(LAN), task.getId(), outsider), ErrorCode.ASSIGNEE_NOT_TEAM_MEMBER);
        task.setStatus(TaskStatus.DONE);
        task.setCompletedAt(NOW);
        assertThatThrownBy(() -> service.update(actor(LAN), task.getId(), update(3L)))
                .isInstanceOfSatisfying(BusinessException.class, error -> {
                    assertThat(error.getErrorCode()).isEqualTo(ErrorCode.INVALID_STATE);
                    assertThat(error.getExtra()).containsEntry("currentStatus", "DONE");
                });
        verify(tasks, never()).saveAndFlush(any());
    }

    // UC-TASK-05

    @Test
    @SuppressWarnings("unchecked")
    void assigneeStartsAndCompletes() {
        service.transition(actor(MINH), task.getId(), Transition.START, new TransitionRequest(3L, null));
        assertThat(task.getStatus()).isEqualTo(TaskStatus.IN_PROGRESS);
        assertThat(task.getStartedAt()).isEqualTo(NOW);

        TaskDetailResponse done = service.transition(actor(MINH), task.getId(), Transition.COMPLETE,
                new TransitionRequest(4L, " "));
        assertThat(done.status()).isEqualTo(TaskStatus.DONE);
        assertThat(task.getCompletedAt()).isEqualTo(NOW);

        ArgumentCaptor<Map<String, Object>> payload = ArgumentCaptor.forClass(Map.class);
        verify(outbox, times(2)).append(eq(KafkaTopics.TASK_STATUS_CHANGED), eq(task.getId()), eq(NOW),
                payload.capture());
        assertThat(payload.getAllValues().getLast()).containsEntry("fromStatus", "IN_PROGRESS")
                .containsEntry("toStatus", "DONE").containsEntry("changedBy", MINH).containsEntry("reason", null)
                .containsEntry("createdBy", LAN).containsEntry("taskVersion", 5L);
        ArgumentCaptor<TaskHistory> entries = ArgumentCaptor.forClass(TaskHistory.class);
        verify(history, times(2)).save(entries.capture());
        assertThat(entries.getAllValues()).allSatisfy(entry ->
                assertThat(entry.getKind()).isEqualTo(HistoryKind.STATUS_CHANGED));
    }

    @Test
    void reopenAndCancelCarryReason() {
        task.setStatus(TaskStatus.DONE);
        task.setCompletedAt(NOW.minusSeconds(60));
        service.transition(actor(OWNER), task.getId(), Transition.REOPEN,
                new TransitionRequest(3L, "Thiếu phần kiểm thử"));
        // Người tạo việc không được mở lại (BR-TASK-03) nhưng được hủy (BR-TASK-04).
        assertCode(() -> service.transition(actor(LAN), task.getId(), Transition.REOPEN,
                new TransitionRequest(4L, null)), ErrorCode.FORBIDDEN);
        assertThat(task.getStatus()).isEqualTo(TaskStatus.IN_PROGRESS);
        assertThat(task.getCompletedAt()).isNull();

        service.transition(actor(LAN), task.getId(), Transition.CANCEL, new TransitionRequest(4L, "Đổi kế hoạch"));
        assertThat(task.getStatus()).isEqualTo(TaskStatus.CANCELLED);
        assertThat(task.getCancelledAt()).isEqualTo(NOW);
        ArgumentCaptor<TaskHistory> entries = ArgumentCaptor.forClass(TaskHistory.class);
        verify(history, times(2)).save(entries.capture());
        assertThat(entries.getAllValues()).extracting(TaskHistory::getNote)
                .containsExactly("Thiếu phần kiểm thử", "Đổi kế hoạch");
    }

    @Test
    void transitionRejectsInvalidMovesRolesAndStaleVersion() {
        assertThatThrownBy(() -> service.transition(actor(MINH), task.getId(), Transition.COMPLETE,
                new TransitionRequest(3L, null))).isInstanceOfSatisfying(BusinessException.class, error -> {
                    assertThat(error.getErrorCode()).isEqualTo(ErrorCode.INVALID_TRANSITION);
                    assertThat(error.getExtra()).containsEntry("currentStatus", "OPEN");
                });
        // Người phụ trách không có quyền hủy; thành viên khác không đổi được trạng thái.
        assertCode(() -> service.transition(actor(MINH), task.getId(), Transition.CANCEL,
                new TransitionRequest(3L, null)), ErrorCode.FORBIDDEN);
        assertCode(() -> service.transition(actor(TUAN), task.getId(), Transition.START,
                new TransitionRequest(3L, null)), ErrorCode.FORBIDDEN);
        assertCode(() -> service.transition(actor(MINH), task.getId(), Transition.START,
                new TransitionRequest(1L, null)), ErrorCode.CONCURRENT_UPDATE);
        task.setStatus(TaskStatus.CANCELLED);
        task.setCancelledAt(NOW);
        assertCode(() -> service.transition(actor(OWNER), task.getId(), Transition.REOPEN,
                new TransitionRequest(3L, null)), ErrorCode.INVALID_TRANSITION);
        verifyNoInteractions(outbox);
    }

    /** TUAN không phải người tạo hay phụ trách: MEMBER bị từ chối, phó nhóm và thư ký sửa, đổi trạng thái được. */
    @Test
    void deputyAndSecretaryManageTasksOfOthers() {
        UpdateTaskRequest denied = update(3L);
        denied.setPriority(Priority.HIGH);
        assertCode(() -> service.update(actor(TUAN), task.getId(), denied), ErrorCode.FORBIDDEN);

        when(teamClient.findMember(TEAM, TUAN)).thenReturn(Optional.of(
                new TeamClient.InternalMember(TEAM, TUAN, "SECRETARY", "Tuấn")));
        assertThat(service.update(actor(TUAN), task.getId(), denied).permissions().canEdit()).isTrue();
        assertThat(task.getPriority()).isEqualTo(Priority.HIGH);

        when(teamClient.findMember(TEAM, TUAN)).thenReturn(Optional.of(
                new TeamClient.InternalMember(TEAM, TUAN, "DEPUTY", "Tuấn")));
        service.transition(actor(TUAN), task.getId(), Transition.CANCEL, new TransitionRequest(4L, "Đổi kế hoạch"));
        assertThat(task.getStatus()).isEqualTo(TaskStatus.CANCELLED);
    }

    @Test
    void suggestedTaskIsHiddenFromMembers() {
        task = aiTask();

        assertCode(() -> service.transition(actor(MINH), task.getId(), Transition.START,
                new TransitionRequest(0L, null)), ErrorCode.NOT_FOUND);
    }

    @Test
    void assigneeAddsNotes() {
        TaskHistoryResponse entry = service.addNote(actor(MINH), task.getId(), new AddNoteRequest(" Đã xong 50% "));

        assertThat(entry.kind()).isEqualTo(HistoryKind.NOTE);
        assertThat(entry.note()).isEqualTo("Đã xong 50%");
        assertThat(entry.changedBy().displayName()).isEqualTo("Minh");
        assertThat(entry.changedAt()).isEqualTo(NOW);
        verifyNoInteractions(outbox);

        assertCode(() -> service.addNote(actor(LAN), task.getId(), new AddNoteRequest("Ghi chú")),
                ErrorCode.FORBIDDEN);
        task.setStatus(TaskStatus.CANCELLED);
        task.setCancelledAt(NOW);
        assertCode(() -> service.addNote(actor(MINH), task.getId(), new AddNoteRequest("Ghi chú")),
                ErrorCode.INVALID_STATE);
    }

    private Task manualTask(TaskStatus status, UUID assignee) {
        Task created = new Task();
        created.setId(UUID.randomUUID());
        created.setTeamId(TEAM);
        created.setTeamName("Nhóm đồ án");
        created.setTitle("Chuẩn bị slide demo");
        created.setStatus(status);
        created.setPriority(Priority.MEDIUM);
        created.setAssigneeId(assignee);
        created.setDueAt(DUE);
        created.setOrigin(TaskOrigin.MANUAL);
        created.setCreatedBy(LAN);
        created.setVersion(3L);
        return created;
    }

    private Task aiTask() {
        Task created = manualTask(TaskStatus.SUGGESTED, MINH);
        created.setOrigin(TaskOrigin.AI);
        created.setCreatedBy(null);
        created.setMeeting(MEETING, "Họp sprint 3", NOW, OWNER);
        created.setAiGeneration(1);
        created.setAiItemKey("item-1");
        created.setVersion(0L);
        return created;
    }

    private static UpdateTaskRequest update(long version) {
        UpdateTaskRequest request = new UpdateTaskRequest();
        request.setVersion(version);
        return request;
    }

    private static Actor actor(UUID userId) {
        return new Actor(userId, BusinessRole.USER, null);
    }

    private static void assertCode(Runnable call, ErrorCode code) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(code));
    }
}
