package vn.meetmate.task.repository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import vn.meetmate.task.common.Priority;
import vn.meetmate.task.common.TaskOrigin;
import vn.meetmate.task.common.TaskStatus;
import vn.meetmate.task.entity.Task;
import vn.meetmate.task.repository.TaskSearch.Due;
import vn.meetmate.task.repository.TaskSearch.Order;
import vn.meetmate.task.repository.TaskSearch.SortField;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** DUY-24: lọc, sort, phân trang của danh sách việc chạy trên H2 chế độ MySQL. */
@DataJpaTest
@Import(TaskSearchRepository.class)
@TestPropertySource(properties = {"spring.flyway.enabled=false", "spring.jpa.hibernate.ddl-auto=create-drop"})
class TaskSearchRepositoryTest {
    private static final UUID TEAM = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    private static final UUID OTHER_TEAM = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaab");
    private static final UUID MEETING = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    private static final UUID LAN = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID MINH = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final Instant NOW = Instant.parse("2026-12-15T05:00:00Z");
    private static final Set<TaskStatus> LISTABLE =
            EnumSet.of(TaskStatus.OPEN, TaskStatus.IN_PROGRESS, TaskStatus.DONE, TaskStatus.CANCELLED);

    @Autowired
    private TaskRepository tasks;
    @Autowired
    private TaskSearchRepository search;

    @BeforeEach
    void setUp() {
        save("Viết báo cáo 100%", TaskStatus.OPEN, Priority.LOW, MINH, NOW.plus(2, ChronoUnit.DAYS), TEAM, null);
        save("Sửa lỗi đăng nhập", TaskStatus.IN_PROGRESS, Priority.HIGH, MINH, NOW.minus(1, ChronoUnit.DAYS), TEAM,
                MEETING);
        save("Chuẩn bị slide", TaskStatus.OPEN, Priority.MEDIUM, null, null, TEAM, MEETING);
        save("Đã xong", TaskStatus.DONE, Priority.HIGH, LAN, NOW.minus(3, ChronoUnit.DAYS), TEAM, null);
        save("Việc gợi ý", TaskStatus.SUGGESTED, Priority.HIGH, MINH, NOW, TEAM, MEETING);
        save("Việc nhóm khác", TaskStatus.OPEN, Priority.HIGH, MINH, NOW.plus(10, ChronoUnit.DAYS), OTHER_TEAM, null);
    }

    @Test
    void defaultOrderPutsTasksWithoutDueDateLastAndSkipsSuggestions() {
        List<String> titles = titles(query(TEAM, null, false, LISTABLE, null, null, null,
                List.of(new Order(SortField.DUE_AT, true)), 0, 20));
        assertThat(titles).containsExactly("Đã xong", "Sửa lỗi đăng nhập", "Viết báo cáo 100%", "Chuẩn bị slide");

        List<String> descending = titles(query(TEAM, null, false, LISTABLE, null, null, null,
                List.of(new Order(SortField.DUE_AT, false)), 0, 20));
        assertThat(descending.getLast()).isEqualTo("Chuẩn bị slide");
    }

    @Test
    void priorityFollowsBusinessOrder() {
        List<String> titles = titles(query(TEAM, null, false, EnumSet.of(TaskStatus.OPEN, TaskStatus.IN_PROGRESS),
                null, null, null, List.of(new Order(SortField.PRIORITY, false)), 0, 20));
        assertThat(titles).containsExactly("Sửa lỗi đăng nhập", "Chuẩn bị slide", "Viết báo cáo 100%");
    }

    @Test
    void filtersCombine() {
        assertThat(titles(query(TEAM, MINH, false, LISTABLE, null, null, null, defaultOrder(), 0, 20)))
                .containsExactly("Sửa lỗi đăng nhập", "Viết báo cáo 100%");
        assertThat(titles(query(TEAM, null, true, LISTABLE, null, null, null, defaultOrder(), 0, 20)))
                .containsExactly("Chuẩn bị slide");
        // Quá hạn chỉ tính việc chưa xong.
        assertThat(titles(query(TEAM, null, false, LISTABLE, Due.OVERDUE, null, null, defaultOrder(), 0, 20)))
                .containsExactly("Sửa lỗi đăng nhập");
        assertThat(titles(query(TEAM, null, false, LISTABLE, Due.NEXT_7_DAYS, null, null, defaultOrder(), 0, 20)))
                .containsExactly("Viết báo cáo 100%");
        assertThat(titles(query(TEAM, null, false, LISTABLE, Due.NONE, null, null, defaultOrder(), 0, 20)))
                .containsExactly("Chuẩn bị slide");
        assertThat(titles(query(TEAM, null, false, LISTABLE, null, Priority.HIGH, null, defaultOrder(), 0, 20)))
                .containsExactly("Đã xong", "Sửa lỗi đăng nhập");
        TaskSearch byMeeting = new TaskSearch(TEAM, null, false, MEETING, LISTABLE, null, null, null, NOW,
                defaultOrder(), 0, 20);
        assertThat(titles(byMeeting)).containsExactly("Sửa lỗi đăng nhập", "Chuẩn bị slide");
    }

    @Test
    void titleSearchIsCaseInsensitiveAndEscapesWildcards() {
        assertThat(titles(query(TEAM, null, false, LISTABLE, null, null, "SLIDE", defaultOrder(), 0, 20)))
                .containsExactly("Chuẩn bị slide");
        assertThat(titles(query(TEAM, null, false, LISTABLE, null, null, "100%", defaultOrder(), 0, 20)))
                .containsExactly("Viết báo cáo 100%");
        assertThat(titles(query(TEAM, null, false, LISTABLE, null, null, "_", defaultOrder(), 0, 20))).isEmpty();
    }

    @Test
    void mineAcrossTeamsWithPaging() {
        TaskSearch.Result first = search.search(new TaskSearch(null, MINH, false, null,
                EnumSet.of(TaskStatus.OPEN, TaskStatus.IN_PROGRESS), null, null, null, NOW, defaultOrder(), 0, 2));
        TaskSearch.Result second = search.search(new TaskSearch(null, MINH, false, null,
                EnumSet.of(TaskStatus.OPEN, TaskStatus.IN_PROGRESS), null, null, null, NOW, defaultOrder(), 1, 2));

        assertThat(first.totalElements()).isEqualTo(3);
        assertThat(first.content()).extracting(Task::getTitle)
                .containsExactly("Sửa lỗi đăng nhập", "Viết báo cáo 100%");
        assertThat(second.content()).extracting(Task::getTitle).containsExactly("Việc nhóm khác");
    }

    private TaskSearch query(UUID teamId, UUID assigneeId, boolean unassigned, Set<TaskStatus> statuses, Due due,
                             Priority priority, String q, List<Order> orders, int page, int size) {
        return new TaskSearch(teamId, assigneeId, unassigned, null, statuses, due, priority, q, NOW, orders, page,
                size);
    }

    private List<String> titles(TaskSearch query) {
        return search.search(query).content().stream().map(Task::getTitle).toList();
    }

    private static List<Order> defaultOrder() {
        return List.of(new Order(SortField.DUE_AT, true));
    }

    private void save(String title, TaskStatus status, Priority priority, UUID assignee, Instant dueAt, UUID teamId,
                      UUID meetingId) {
        Task task = new Task();
        task.setId(UUID.randomUUID());
        task.setTeamId(teamId);
        task.setTeamName("Nhóm");
        task.setTitle(title);
        task.setStatus(status);
        task.setPriority(priority);
        task.setAssigneeId(assignee);
        task.setDueAt(dueAt);
        if (status == TaskStatus.SUGGESTED) {
            task.setOrigin(TaskOrigin.AI);
            task.setAiGeneration(1);
            task.setAiItemKey(title);
        } else {
            task.setOrigin(TaskOrigin.MANUAL);
            task.setCreatedBy(LAN);
        }
        if (meetingId != null) {
            task.setMeeting(meetingId, "Họp sprint 3", NOW.minus(1, ChronoUnit.DAYS), LAN);
        }
        tasks.saveAndFlush(task);
    }
}
