package vn.meetmate.task.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Validation;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import vn.meetmate.task.common.TaskOrigin;
import vn.meetmate.task.common.TaskStatus;
import vn.meetmate.task.entity.Task;
import vn.meetmate.task.repository.OutboxEventRepository;
import vn.meetmate.task.repository.TaskHistoryRepository;
import vn.meetmate.task.repository.TaskRepository;
import vn.meetmate.task.service.TeamRemovalService;
import vn.meetmate.task.service.impl.TeamRemovalServiceImpl;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest(properties = {"spring.flyway.enabled=false", "spring.jpa.hibernate.ddl-auto=create-drop"})
@Import({TeamRemovalServiceImpl.class, ProcessedEventClaimer.class, OutboxWriter.class, TeamEventsListenerTest.Config.class})
class TeamEventsListenerTest {
    private static final UUID TEAM = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    private static final UUID USER = UUID.fromString("33333333-3333-4333-8333-333333333333");

    @TestConfiguration
    static class Config {
        @Bean Clock clock() { return Clock.systemUTC(); }
        @Bean ObjectMapper json() { return new ObjectMapper().findAndRegisterModules(); }
    }

    @Autowired TaskRepository tasks;
    @Autowired TaskHistoryRepository history;
    @Autowired OutboxEventRepository outbox;
    @Autowired ObjectMapper mapper;
    @Autowired TeamRemovalService service;
    @Autowired JdbcTemplate jdbc;

    private Task save(UUID team, UUID user, TaskStatus status) {
        Task task = new Task();
        task.setId(UUID.randomUUID());
        task.setTeamId(team);
        task.setTeamName("Nhóm");
        task.setTitle("Việc " + status);
        task.setStatus(status);
        task.setOrigin(TaskOrigin.MANUAL);
        task.setCreatedBy(UUID.randomUUID());
        task.setAssigneeId(user);
        return tasks.saveAndFlush(task);
    }

    private void receive(String key, String body) {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            new TeamEventsListener(new EventDecoder(mapper, factory.getValidator()), service)
                    .onMessage(new ConsumerRecord<>(KafkaTopics.TEAM_MEMBER_REMOVED, 0, 0, key, body));
        }
    }

    private String sample() throws Exception {
        Path path = Path.of("docs/kafka/samples/team.member-removed.json");
        return Files.readString(Files.exists(path) ? path : Path.of("..").resolve(path));
    }

    @Test
    void clearsOnlyActiveAssignmentsAndDeduplicates() throws Exception {
        jdbc.execute("SET MODE MySQL");
        Task open = save(TEAM, USER, TaskStatus.OPEN);
        Task active = save(TEAM, USER, TaskStatus.IN_PROGRESS);
        Task done = save(TEAM, USER, TaskStatus.DONE);
        Task other = save(UUID.randomUUID(), USER, TaskStatus.OPEN);
        Task colleague = save(TEAM, UUID.randomUUID(), TaskStatus.OPEN);
        receive(TEAM.toString(), sample());
        receive(TEAM.toString(), sample());

        assertThat(open.getAssigneeId()).isNull();
        assertThat(active.getAssigneeId()).isNull();
        assertThat(done.getAssigneeId()).isEqualTo(USER);
        assertThat(other.getAssigneeId()).isEqualTo(USER);
        assertThat(colleague.getAssigneeId()).isNotNull();
        assertThat(history.findAll()).hasSize(2).allSatisfy(h -> {
            assertThat(h.getOldValue()).isEqualTo(USER.toString());
            assertThat(h.getNewValue()).isNull();
            assertThat(h.getChangedBy()).isNull();
        });
        assertThat(outbox.count()).isEqualTo(3);
        int assigned = 0;
        for (var row : outbox.findAll()) {
            var payload = mapper.readTree(row.getPayload());
            if (row.getEventType().equals(KafkaTopics.TASK_ASSIGNED)) {
                assigned++;
                assertThat(payload.get("previousAssigneeId").asText()).isEqualTo(USER.toString());
                assertThat(payload.get("assigneeId").isNull()).isTrue();
                assertThat(payload.get("assignedBy").isNull()).isTrue();
                assertThat(payload.get("reason").asText()).isEqualTo("MEMBER_REMOVED");
                assertThat(payload.get("taskVersion").asLong()).isEqualTo(1);
            } else {
                assertThat(row.getEventType()).isEqualTo(KafkaTopics.TASKS_UNASSIGNED);
                assertThat(payload.get("tasks").size()).isEqualTo(2);
                assertThat(payload.get("sourceMessageId")).isEqualTo(mapper.readTree(sample()).get("messageId"));
            }
        }
        assertThat(assigned).isEqualTo(2);
    }

    @Test
    void rejectsWrongKeyAndPublishesEmptyListForVoluntaryLeave() throws Exception {
        jdbc.execute("SET MODE MySQL");
        String body = sample().replace("REMOVED_BY_OWNER", "LEFT");
        assertThatThrownBy(() -> receive(UUID.randomUUID().toString(), body)).isInstanceOf(InvalidEventException.class);
        receive(TEAM.toString(), body);
        assertThat(outbox.count()).isOne();
        assertThat(mapper.readTree(outbox.findAll().getFirst().getPayload()).get("tasks").size()).isZero();
    }
}
