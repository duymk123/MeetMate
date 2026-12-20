package vn.meetmate.task.service.impl;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import vn.meetmate.task.common.ErrorCode;
import vn.meetmate.task.common.Priority;
import vn.meetmate.task.common.StatsPeriod;
import vn.meetmate.task.common.TaskOrigin;
import vn.meetmate.task.common.TaskStatus;
import vn.meetmate.task.dto.response.TaskStatsResponse;
import vn.meetmate.task.entity.Task;
import vn.meetmate.task.exception.BusinessException;
import vn.meetmate.task.repository.TaskRepository;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** DUY-35: cách đếm thống kê công việc của admin, chạy trên H2 chế độ MySQL. */
@DataJpaTest
@Import({TaskStatsServiceImpl.class, TaskStatsServiceImplTest.Config.class})
@TestPropertySource(properties = {"spring.flyway.enabled=false", "spring.jpa.hibernate.ddl-auto=create-drop"})
class TaskStatsServiceImplTest {
    private static final UUID TEAM = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    private static final UUID MEETING = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    private static final UUID LAN = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final Instant NOW = Instant.parse("2026-12-16T10:00:00Z");

    @TestConfiguration
    static class Config {
        @Bean
        Clock clock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }

    @Autowired
    private TaskStatsServiceImpl service;
    @Autowired
    private TaskRepository tasks;
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void countsTasksSuggestionsAndCompletionInPeriod() {
        save(TaskStatus.DONE, TaskOrigin.MANUAL, 2, null);
        save(TaskStatus.OPEN, TaskOrigin.MANUAL, 3, null);
        save(TaskStatus.CANCELLED, TaskOrigin.MANUAL, 4, null);
        save(TaskStatus.DONE, TaskOrigin.AI, 1, 1);
        save(TaskStatus.IN_PROGRESS, TaskOrigin.AI, 1, 1);
        save(TaskStatus.REJECTED, TaskOrigin.AI, 1, 1);
        save(TaskStatus.SUGGESTED, TaskOrigin.AI, 1, null);
        // Ngoài kỳ 7 ngày nhưng trong 30 ngày.
        save(TaskStatus.DONE, TaskOrigin.MANUAL, 10, null);
        save(TaskStatus.OPEN, TaskOrigin.AI, 20, 20);

        TaskStatsResponse week = service.stats(StatsPeriod.DAYS_7);
        assertThat(week.period()).isEqualTo(StatsPeriod.DAYS_7);
        assertThat(week.tasksCreated()).isEqualTo(5);
        assertThat(week.tasksFromAi()).isEqualTo(2);
        assertThat(week.suggestionsAccepted()).isEqualTo(2);
        assertThat(week.suggestionsRejected()).isEqualTo(1);
        // DONE 2 trên 4 việc không bị hủy.
        assertThat(week.completionRate()).isEqualTo(0.5);

        TaskStatsResponse month = service.stats(StatsPeriod.DAYS_30);
        assertThat(month.tasksCreated()).isEqualTo(7);
        assertThat(month.tasksFromAi()).isEqualTo(3);
        assertThat(month.suggestionsAccepted()).isEqualTo(3);
        assertThat(month.completionRate()).isEqualTo(0.5);
    }

    @Test
    void emptyPeriodHasZeroRateAndUnknownPeriodIsRejected() {
        TaskStatsResponse stats = service.stats(StatsPeriod.DAYS_90);
        assertThat(stats.tasksCreated()).isZero();
        assertThat(stats.completionRate()).isZero();

        assertThatThrownBy(() -> StatsPeriod.parse("1y"))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
        assertThat(StatsPeriod.parse("90d")).isEqualTo(StatsPeriod.DAYS_90);
    }

    /** created_at do @CreationTimestamp đặt, nên sửa thẳng bằng SQL để đặt ngày tạo trong quá khứ. */
    private void save(TaskStatus status, TaskOrigin origin, int createdDaysAgo, Integer reviewedDaysAgo) {
        Task task = new Task();
        task.setId(UUID.randomUUID());
        task.setTeamId(TEAM);
        task.setTeamName("Nhóm");
        task.setTitle("Việc " + status);
        task.setStatus(status);
        task.setPriority(Priority.MEDIUM);
        task.setOrigin(origin);
        if (origin == TaskOrigin.AI) {
            task.setAiGeneration(1);
            task.setAiItemKey(task.getId().toString().substring(0, 8));
            task.setMeeting(MEETING, "Họp sprint 3", NOW.minus(30, ChronoUnit.DAYS), LAN);
        } else {
            task.setCreatedBy(LAN);
        }
        if (reviewedDaysAgo != null) {
            task.setReviewedBy(LAN);
            task.setReviewedAt(NOW.minus(reviewedDaysAgo, ChronoUnit.DAYS));
        }
        if (status == TaskStatus.DONE) {
            task.setCompletedAt(NOW);
        } else if (status == TaskStatus.CANCELLED) {
            task.setCancelledAt(NOW);
        }
        tasks.saveAndFlush(task);
        jdbc.update("update tasks set created_at = ? where id = ?",
                Timestamp.from(NOW.minus(createdDaysAgo, ChronoUnit.DAYS)), task.getId().toString());
    }
}
