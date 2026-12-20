package vn.meetmate.task.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import vn.meetmate.task.client.TeamClient;
import vn.meetmate.task.common.ErrorCode;
import vn.meetmate.task.common.HistoryKind;
import vn.meetmate.task.common.Priority;
import vn.meetmate.task.common.TaskOrigin;
import vn.meetmate.task.common.TaskStatus;
import vn.meetmate.task.entity.Task;
import vn.meetmate.task.entity.TaskHistory;
import vn.meetmate.task.entity.TaskSource;
import vn.meetmate.task.exception.BusinessException;
import vn.meetmate.task.messaging.InvalidEventException;
import vn.meetmate.task.messaging.KafkaTopics;
import vn.meetmate.task.messaging.OutboxWriter;
import vn.meetmate.task.messaging.ProcessedEventClaimer;
import vn.meetmate.task.messaging.event.ActionItemsExtracted;
import vn.meetmate.task.repository.TaskHistoryRepository;
import vn.meetmate.task.repository.TaskRepository;
import vn.meetmate.task.repository.TaskSourceRepository;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** DUY-19: UC-TASK-01 bước 5, 6, A1, A3, E2 và dedup. */
class SuggestionImportServiceImplTest {
    private static final UUID TEAM = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    private static final UUID MEETING = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    private static final UUID LAN = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID MINH = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID LEFT = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final UUID JOB = UUID.fromString("88888888-8888-4888-8888-888888888881");
    private static final Instant NOW = Instant.parse("2026-12-15T04:04:05Z");
    private static final Instant STARTED = Instant.parse("2026-12-15T02:58:00Z");

    private final TaskRepository tasks = mock(TaskRepository.class);
    private final TaskSourceRepository sources = mock(TaskSourceRepository.class);
    private final TaskHistoryRepository history = mock(TaskHistoryRepository.class);
    private final TeamClient teamClient = mock(TeamClient.class);
    private final ProcessedEventClaimer claimer = mock(ProcessedEventClaimer.class);
    private final OutboxWriter outbox = mock(OutboxWriter.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private SuggestionImportServiceImpl service;

    @BeforeEach
    void setUp() {
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(claimer.claim(any())).thenReturn(true);
        when(tasks.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
        when(teamClient.teamName(TEAM)).thenReturn("Nhóm đồ án MeetMate");
        when(teamClient.findMember(TEAM, MINH)).thenReturn(Optional.of(
                new TeamClient.InternalMember(TEAM, MINH, "MEMBER", "Minh")));
        when(teamClient.findMember(TEAM, LEFT)).thenReturn(Optional.empty());
        service = new SuggestionImportServiceImpl(tasks, sources, history, teamClient, claimer, outbox,
                Clock.fixed(NOW, ZoneOffset.UTC), transactions);
    }

    @Test
    @SuppressWarnings("unchecked")
    void createsSuggestionsWithEvidenceAndEmitsEvent() {
        boolean processed = service.importSuggestions(event(1, false,
                item("item-1", MINH, "Minh"), item("item-2", LEFT, "Tuấn"), item("item-3", null, null)));

        assertThat(processed).isTrue();
        ArgumentCaptor<Task> saved = ArgumentCaptor.forClass(Task.class);
        verify(tasks, org.mockito.Mockito.times(3)).saveAndFlush(saved.capture());
        Task first = saved.getAllValues().getFirst();
        assertThat(first.getStatus()).isEqualTo(TaskStatus.SUGGESTED);
        assertThat(first.getOrigin()).isEqualTo(TaskOrigin.AI);
        assertThat(first.getCreatedBy()).isNull();
        assertThat(first.getTeamName()).isEqualTo("Nhóm đồ án MeetMate");
        assertThat(first.getMeetingTitle()).isEqualTo("Họp sprint 3");
        assertThat(first.getMeetingStartedAt()).isEqualTo(STARTED);
        assertThat(first.getMeetingHostId()).isEqualTo(LAN);
        assertThat(first.getAiGeneration()).isEqualTo(1);
        assertThat(first.getAiItemKey()).isEqualTo("item-1");
        assertThat(first.getPriority()).isEqualTo(Priority.HIGH);
        // BR-TASK-01: người không còn trong nhóm bị để trống, tên gợi ý vẫn giữ trong task_sources.
        assertThat(saved.getAllValues()).extracting(Task::getAssigneeId).containsExactly(MINH, null, null);

        ArgumentCaptor<TaskSource> source = ArgumentCaptor.forClass(TaskSource.class);
        verify(sources, org.mockito.Mockito.times(3)).save(source.capture());
        TaskSource second = source.getAllValues().get(1);
        assertThat(second.getSuggestedAssigneeId()).isEqualTo(LEFT);
        assertThat(second.getSuggestedAssigneeName()).isEqualTo("Tuấn");
        assertThat(second.getAiJobId()).isEqualTo(JOB);
        assertThat(second.getPromptVersion()).isEqualTo("extraction-v1");
        assertThat(second.getConfidence()).isEqualByComparingTo("0.857");
        assertThat(second.getCreatedAt()).isEqualTo(NOW);

        ArgumentCaptor<TaskHistory> entries = ArgumentCaptor.forClass(TaskHistory.class);
        verify(history, org.mockito.Mockito.times(3)).save(entries.capture());
        assertThat(entries.getAllValues()).allSatisfy(entry -> {
            assertThat(entry.getKind()).isEqualTo(HistoryKind.CREATED);
            assertThat(entry.getChangedBy()).isNull();
        });

        ArgumentCaptor<Map<String, Object>> payload = ArgumentCaptor.forClass(Map.class);
        verify(outbox).append(eq(KafkaTopics.TASKS_SUGGESTED), eq(MEETING), eq(NOW), payload.capture());
        assertThat(payload.getValue()).containsEntry("teamId", TEAM).containsEntry("hostId", LAN)
                .containsEntry("meetingTitle", "Họp sprint 3").containsEntry("generation", 1)
                .containsEntry("suggestedCount", 3).containsEntry("replacedCount", 0);
        verify(tasks, never()).deleteSuggestedByMeetingId(any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void reextractionReplacesPendingSuggestions() {
        when(tasks.deleteSuggestedByMeetingId(MEETING)).thenReturn(2);

        service.importSuggestions(event(2, true, item("item-1", null, null)));

        ArgumentCaptor<Map<String, Object>> payload = ArgumentCaptor.forClass(Map.class);
        verify(outbox).append(eq(KafkaTopics.TASKS_SUGGESTED), eq(MEETING), eq(NOW), payload.capture());
        assertThat(payload.getValue()).containsEntry("generation", 2).containsEntry("suggestedCount", 1)
                .containsEntry("replacedCount", 2);
    }

    @Test
    @SuppressWarnings("unchecked")
    void emptyExtractionStillEmitsWithoutCallingTeamService() {
        service.importSuggestions(event(1, false));

        verifyNoInteractions(teamClient);
        verify(tasks, never()).saveAndFlush(any());
        ArgumentCaptor<Map<String, Object>> payload = ArgumentCaptor.forClass(Map.class);
        verify(outbox).append(eq(KafkaTopics.TASKS_SUGGESTED), eq(MEETING), eq(NOW), payload.capture());
        assertThat(payload.getValue()).containsEntry("suggestedCount", 0);
    }

    @Test
    void replayedMessageWritesNothing() {
        when(claimer.claim(any())).thenReturn(false);

        assertThat(service.importSuggestions(event(1, false, item("item-1", MINH, "Minh")))).isFalse();

        verify(tasks, never()).saveAndFlush(any());
        verify(tasks, never()).deleteSuggestedByMeetingId(any());
        verifyNoInteractions(outbox, sources, history);
    }

    @Test
    void itemsAlreadyCreatedForGenerationAreSkipped() {
        when(tasks.findAiItemKeys(MEETING, 1)).thenReturn(List.of("item-1"));

        service.importSuggestions(event(1, false, item("item-1", null, null), item("item-2", null, null)));

        ArgumentCaptor<Task> saved = ArgumentCaptor.forClass(Task.class);
        verify(tasks).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getAiItemKey()).isEqualTo("item-2");
    }

    @Test
    void duplicateItemKeyIsInvalid() {
        assertThatThrownBy(() -> service.importSuggestions(event(1, false, item("item-1", null, null),
                item("item-1", null, null)))).isInstanceOf(InvalidEventException.class);
        verifyNoInteractions(claimer, outbox);
    }

    @Test
    void teamOutageFailsBeforeAnyWrite() {
        when(teamClient.findMember(TEAM, MINH)).thenThrow(
                new BusinessException(ErrorCode.TEAM_SERVICE_UNAVAILABLE, "Team service unavailable"));

        assertThatThrownBy(() -> service.importSuggestions(event(1, false, item("item-1", MINH, "Minh"))))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(claimer, outbox);
        verify(tasks, never()).findAiItemKeys(any(), anyInt());
    }

    private static ActionItemsExtracted event(int generation, boolean replace, ActionItemsExtracted.Item... items) {
        return new ActionItemsExtracted(UUID.randomUUID(), KafkaTopics.ACTIONITEMS_EXTRACTED, NOW, MEETING, TEAM, LAN,
                "Họp sprint 3", STARTED, JOB, generation, replace, "extraction-v1", List.of(items));
    }

    private static ActionItemsExtracted.Item item(String key, UUID assignee, String assigneeName) {
        return new ActionItemsExtracted.Item(key, "Hoàn thiện màn hình biên bản", "Thêm nút phát hành", assignee,
                assigneeName, Instant.parse("2026-12-17T10:00:00Z"), "trước thứ Năm", Priority.HIGH,
                List.of(UUID.randomUUID()), "Minh làm nốt màn hình biên bản", "Lan", 2_100_000L,
                new BigDecimal("0.8567"));
    }
}
