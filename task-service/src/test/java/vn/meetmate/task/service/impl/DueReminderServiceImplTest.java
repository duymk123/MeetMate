package vn.meetmate.task.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import vn.meetmate.task.client.TeamClient;
import vn.meetmate.task.common.ErrorCode;
import vn.meetmate.task.common.Priority;
import vn.meetmate.task.common.TaskOrigin;
import vn.meetmate.task.common.TaskStatus;
import vn.meetmate.task.entity.OutboxEvent;
import vn.meetmate.task.entity.Task;
import vn.meetmate.task.exception.BusinessException;
import vn.meetmate.task.messaging.OutboxWriter;
import vn.meetmate.task.repository.OutboxEventRepository;
import vn.meetmate.task.repository.TaskRepository;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;

/** DUY-34: UC-TASK-07 chạy trên H2 chế độ MySQL, outbox thật, team-service giả. */
@DataJpaTest
@Import({DueReminderServiceImpl.class, OutboxWriter.class, DueReminderServiceImplTest.Config.class})
@TestPropertySource(properties = {"spring.flyway.enabled=false", "spring.jpa.hibernate.ddl-auto=create-drop"})
class DueReminderServiceImplTest {
    private static final UUID TEAM = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    private static final UUID OTHER_TEAM = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaab");
    private static final UUID MEETING = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    private static final UUID LAN = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID MINH = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final Instant NOW = Instant.parse("2026-12-16T10:00:00Z");

    @TestConfiguration
    static class Config {
        @Bean
        Clock clock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }

        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper().registerModule(new JavaTimeModule())
                    .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        }
    }

    @Autowired
    private DueReminderServiceImpl service;
    @Autowired
    private TaskRepository tasks;
    @Autowired
    private OutboxEventRepository outbox;
    @Autowired
    private ObjectMapper mapper;
    @MockitoBean
    private TeamClient teamClient;

    @BeforeEach
    void setUp() {
        when(teamClient.timezone(TEAM)).thenReturn("Asia/Ho_Chi_Minh");
    }

    @Test
    void remindsOnlyActiveAssignedTasksWithin24Hours() throws Exception {
        Task soon = save("Hoàn thiện màn hình biên bản", TaskStatus.OPEN, MINH, NOW.plus(3, ChronoUnit.HOURS), TEAM);
        save("Còn xa", TaskStatus.IN_PROGRESS, MINH, NOW.plus(30, ChronoUnit.HOURS), TEAM);
        save("Chưa giao", TaskStatus.OPEN, null, NOW.plus(2, ChronoUnit.HOURS), TEAM);
        save("Đã xong", TaskStatus.DONE, MINH, NOW.plus(2, ChronoUnit.HOURS), TEAM);
        save("Không hạn", TaskStatus.OPEN, MINH, null, TEAM);

        assertThat(service.remindDueSoon()).isEqualTo(1);
        assertThat(service.remindDueSoon()).isZero();

        List<OutboxEvent> events = outbox.findAll();
        assertThat(events).hasSize(1);
        assertThat(events.getFirst().getEventType()).isEqualTo("task.due-soon");
        assertThat(events.getFirst().getAggregateId()).isEqualTo(soon.getId());
        JsonNode payload = mapper.readTree(events.getFirst().getPayload());
        assertThat(payload.get("taskId").asText()).isEqualTo(soon.getId().toString());
        assertThat(payload.get("taskVersion").asLong()).isZero();
        assertThat(payload.get("assigneeId").asText()).isEqualTo(MINH.toString());
        assertThat(payload.get("timezone").asText()).isEqualTo("Asia/Ho_Chi_Minh");
        assertThat(payload.get("dueAt").asText()).isEqualTo("2026-12-16T13:00:00Z");
        assertThat(payload.get("meetingId").asText()).isEqualTo(MEETING.toString());
        assertThat(payload.get("meetingHostId").asText()).isEqualTo(LAN.toString());
        assertThat(payload.has("createdBy")).isTrue();

        Task reloaded = tasks.findById(soon.getId()).orElseThrow();
        assertThat(reloaded.getDueSoonNotifiedAt()).isEqualTo(NOW);
        assertThat(reloaded.getVersion()).isZero();
    }

    @Test
    void overdueIsReportedOnceAndNotAsDueSoon() {
        Task late = save("Gửi báo cáo", TaskStatus.IN_PROGRESS, MINH, NOW.minus(15, ChronoUnit.MINUTES), TEAM);

        assertThat(service.remindDueSoon()).isZero();
        assertThat(service.reportOverdue()).isEqualTo(1);
        assertThat(service.reportOverdue()).isZero();

        assertThat(outbox.findAll()).extracting(OutboxEvent::getEventType).containsExactly("task.overdue");
        assertThat(tasks.findById(late.getId()).orElseThrow().getOverdueNotifiedAt()).isEqualTo(NOW);
    }

    @Test
    void changingDueDateRemindsAgain() {
        Task task = save("Chuẩn bị slide", TaskStatus.OPEN, MINH, NOW.plus(2, ChronoUnit.HOURS), TEAM);
        assertThat(service.remindDueSoon()).isEqualTo(1);

        // A1: UC-TASK-04 đổi hạn đặt lại cờ, việc được nhắc theo hạn mới.
        Task loaded = tasks.findById(task.getId()).orElseThrow();
        loaded.changeDueAt(NOW.plus(5, ChronoUnit.HOURS));
        tasks.saveAndFlush(loaded);

        assertThat(service.remindDueSoon()).isEqualTo(1);
        assertThat(outbox.findAll()).hasSize(2);
    }

    @Test
    void teamServiceErrorSkipsOnlyThatTeamUntilNextRun() {
        when(teamClient.timezone(OTHER_TEAM)).thenThrow(
                new BusinessException(ErrorCode.TEAM_SERVICE_UNAVAILABLE, "Team service unavailable"));
        save("Việc nhóm A", TaskStatus.OPEN, MINH, NOW.plus(1, ChronoUnit.HOURS), TEAM);
        Task other = save("Việc nhóm B", TaskStatus.OPEN, MINH, NOW.plus(1, ChronoUnit.HOURS), OTHER_TEAM);

        assertThat(service.remindDueSoon()).isEqualTo(1);
        assertThat(tasks.findById(other.getId()).orElseThrow().getDueSoonNotifiedAt()).isNull();

        doReturn("Asia/Bangkok").when(teamClient).timezone(OTHER_TEAM);
        assertThat(service.remindDueSoon()).isEqualTo(1);
        assertThat(outbox.findAll()).hasSize(2);
    }

    @Test
    void markingNeedsTheVersionThatWasRead() {
        Task task = save("Việc vừa bị sửa", TaskStatus.OPEN, MINH, NOW.plus(1, ChronoUnit.HOURS), TEAM);

        assertThat(tasks.markDueSoonNotified(task.getId(), task.getVersion() + 1, NOW)).isZero();
        assertThat(tasks.markDueSoonNotified(task.getId(), task.getVersion(), NOW)).isEqualTo(1);
        assertThat(tasks.markDueSoonNotified(task.getId(), task.getVersion(), NOW)).isZero();
    }

    private Task save(String title, TaskStatus status, UUID assignee, Instant dueAt, UUID teamId) {
        Task task = new Task();
        task.setId(UUID.randomUUID());
        task.setTeamId(teamId);
        task.setTeamName("Nhóm");
        task.setTitle(title);
        task.setStatus(status);
        task.setPriority(Priority.MEDIUM);
        task.setAssigneeId(assignee);
        task.setDueAt(dueAt);
        task.setOrigin(TaskOrigin.MANUAL);
        task.setCreatedBy(LAN);
        if (status == TaskStatus.DONE) {
            task.setCompletedAt(NOW.minus(1, ChronoUnit.HOURS));
        }
        task.setMeeting(MEETING, "Họp sprint 3", NOW.minus(1, ChronoUnit.DAYS), LAN);
        return tasks.saveAndFlush(task);
    }
}
