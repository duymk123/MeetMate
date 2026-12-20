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
import vn.meetmate.task.dto.request.CreateTaskRequest;
import vn.meetmate.task.entity.Task;
import vn.meetmate.task.entity.TaskHistory;
import vn.meetmate.task.exception.BusinessException;
import vn.meetmate.task.messaging.KafkaTopics;
import vn.meetmate.task.messaging.OutboxWriter;
import vn.meetmate.task.repository.TaskHistoryRepository;
import vn.meetmate.task.repository.TaskRepository;
import vn.meetmate.task.repository.TaskSourceRepository;
import vn.meetmate.task.service.TaskService.CreateResult;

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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** DUY-21: UC-TASK-03 tạo việc thủ công, Idempotency-Key (P9). */
class TaskServiceImplTest {
    private static final UUID TEAM = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    private static final UUID MEETING = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    private static final UUID LAN = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID MINH = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID OUTSIDER = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final Actor ACTOR = new Actor(MINH, BusinessRole.USER, "minh@meetmate.local");
    private static final Instant NOW = Instant.parse("2026-12-15T05:00:00Z");
    private static final String KEY = "6f1c2d3e-4b5a-4c6d-8e7f-0123456789ab";

    private final TaskRepository tasks = mock(TaskRepository.class);
    private final TaskHistoryRepository history = mock(TaskHistoryRepository.class);
    private final TeamClient teamClient = mock(TeamClient.class);
    private final MeetingClient meetingClient = mock(MeetingClient.class);
    private final UserDirectory users = mock(UserDirectory.class);
    private final OutboxWriter outbox = mock(OutboxWriter.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private TaskServiceImpl service;

    @BeforeEach
    void setUp() {
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(tasks.saveAndFlush(any())).thenAnswer(call -> {
            Task task = call.getArgument(0);
            task.setVersion(0L);
            return task;
        });
        when(tasks.findByCreatedByAndIdempotencyKey(any(), any())).thenReturn(Optional.empty());
        when(teamClient.findMember(TEAM, MINH)).thenReturn(Optional.of(member(MINH, "MEMBER")));
        when(teamClient.findMember(TEAM, LAN)).thenReturn(Optional.of(member(LAN, "OWNER")));
        when(teamClient.findMember(TEAM, OUTSIDER)).thenReturn(Optional.empty());
        when(teamClient.teamName(TEAM)).thenReturn("Nhóm đồ án MeetMate");
        when(users.profiles(anyCollection())).thenReturn(Map.of(
                LAN, new UserDirectory.Profile(LAN, "Lan", null),
                MINH, new UserDirectory.Profile(MINH, "Minh", null)));
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        service = new TaskServiceImpl(tasks, history, teamClient, meetingClient,
                new TaskViewAssembler(mock(TaskSourceRepository.class), users, clock), outbox,
                new ObjectMapper().findAndRegisterModules(), clock, transactions);
    }

    @Test
    @SuppressWarnings("unchecked")
    void createsOpenTaskFromMeetingAndEmitsAssigned() {
        when(meetingClient.getMeeting(MEETING)).thenReturn(new MeetingClient.InternalMeeting(MEETING, TEAM,
                "Họp sprint 3", "ENDED", LAN, Instant.parse("2026-12-15T02:58:00Z")));

        CreateResult result = service.create(ACTOR, request(MEETING, LAN), KEY);

        assertThat(result.created()).isTrue();
        ArgumentCaptor<Task> saved = ArgumentCaptor.forClass(Task.class);
        verify(tasks).saveAndFlush(saved.capture());
        Task task = saved.getValue();
        assertThat(task.getStatus()).isEqualTo(TaskStatus.OPEN);
        assertThat(task.getOrigin()).isEqualTo(TaskOrigin.MANUAL);
        assertThat(task.getCreatedBy()).isEqualTo(MINH);
        assertThat(task.getTeamName()).isEqualTo("Nhóm đồ án MeetMate");
        assertThat(task.getMeetingTitle()).isEqualTo("Họp sprint 3");
        assertThat(task.getMeetingHostId()).isEqualTo(LAN);
        assertThat(task.getPriority()).isEqualTo(Priority.MEDIUM);
        assertThat(task.getIdempotencyKey()).isEqualTo(KEY);
        assertThat(task.getRequestHash()).hasSize(64);

        ArgumentCaptor<TaskHistory> entry = ArgumentCaptor.forClass(TaskHistory.class);
        verify(history).save(entry.capture());
        assertThat(entry.getValue().getKind()).isEqualTo(HistoryKind.CREATED);
        assertThat(entry.getValue().getChangedBy()).isEqualTo(MINH);

        ArgumentCaptor<Map<String, Object>> payload = ArgumentCaptor.forClass(Map.class);
        verify(outbox).append(eq(KafkaTopics.TASK_ASSIGNED), eq(task.getId()), eq(NOW), payload.capture());
        assertThat(payload.getValue()).containsEntry("taskVersion", 0L).containsEntry("teamId", TEAM)
                .containsEntry("meetingId", MEETING).containsEntry("meetingHostId", LAN)
                .containsEntry("createdBy", MINH).containsEntry("assigneeId", LAN)
                .containsEntry("previousAssigneeId", null).containsEntry("assignedBy", MINH)
                .containsEntry("reason", "CREATED");

        assertThat(result.task().assignee().displayName()).isEqualTo("Lan");
        assertThat(result.task().createdBy().displayName()).isEqualTo("Minh");
        assertThat(result.task().aiExtracted()).isFalse();
        assertThat(result.task().permissions().canEdit()).isTrue();
        assertThat(result.task().permissions().canChangeStatus()).isFalse();
    }

    @Test
    void unassignedTaskEmitsNothing() {
        service.create(ACTOR, request(null, null), null);

        verifyNoInteractions(outbox, meetingClient);
    }

    @Test
    void rejectsOutsidersAssigneesAndMeetingsOfOtherTeams() {
        assertCode(() -> service.create(new Actor(OUTSIDER, BusinessRole.USER, null), request(null, null), null),
                ErrorCode.NOT_FOUND);
        assertCode(() -> service.create(ACTOR, request(null, OUTSIDER), null), ErrorCode.ASSIGNEE_NOT_TEAM_MEMBER);
        when(meetingClient.getMeeting(MEETING)).thenReturn(new MeetingClient.InternalMeeting(MEETING,
                UUID.randomUUID(), "Họp nhóm khác", "ENDED", LAN, null));
        assertCode(() -> service.create(ACTOR, request(MEETING, null), null), ErrorCode.NOT_FOUND);
        assertCode(() -> service.create(ACTOR, request(null, null), "not-a-uuid"), ErrorCode.VALIDATION_ERROR);
        verify(tasks, never()).saveAndFlush(any());
    }

    @Test
    void sameKeyReplaysAndDifferentBodyIsRejected() {
        service.create(ACTOR, request(null, null), KEY);
        ArgumentCaptor<Task> saved = ArgumentCaptor.forClass(Task.class);
        verify(tasks).saveAndFlush(saved.capture());
        when(tasks.findByCreatedByAndIdempotencyKey(MINH, KEY)).thenReturn(Optional.of(saved.getValue()));

        CreateResult replay = service.create(ACTOR, request(null, null), KEY.toUpperCase());

        assertThat(replay.created()).isFalse();
        assertThat(replay.task().taskId()).isEqualTo(saved.getValue().getId());
        assertCode(() -> service.create(ACTOR, new CreateTaskRequest(TEAM, null, "Tiêu đề khác", null, null, null,
                null), KEY), ErrorCode.IDEMPOTENCY_KEY_REUSED);
        verify(tasks).saveAndFlush(any());
    }

    private static CreateTaskRequest request(UUID meetingId, UUID assigneeId) {
        return new CreateTaskRequest(TEAM, meetingId, "Chuẩn bị slide demo", "Slide cho buổi demo thứ Sáu",
                assigneeId, Instant.parse("2026-12-18T10:00:00Z"), null);
    }

    private static TeamClient.InternalMember member(UUID userId, String role) {
        return new TeamClient.InternalMember(TEAM, userId, role, "Tên");
    }

    private static void assertCode(Runnable call, ErrorCode code) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(code));
    }
}
