package vn.meetmate.task.repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import vn.meetmate.task.common.Priority;
import vn.meetmate.task.common.TaskStatus;
import vn.meetmate.task.entity.Task;

import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Danh sách việc có lọc, sort, phân trang (UC-TASK-06). Viết bằng Criteria vì sort theo hạn phải đưa việc không hạn
 * xuống cuối, và sort theo ưu tiên phải theo HIGH, MEDIUM, LOW chứ không theo chữ cái.
 */
@Repository
public class TaskSearchRepository {

    @PersistenceContext
    private EntityManager em;

    @Transactional(readOnly = true)
    public TaskSearch.Result search(TaskSearch search) {
        CriteriaBuilder cb = em.getCriteriaBuilder();

        CriteriaQuery<Long> count = cb.createQuery(Long.class);
        Root<Task> countRoot = count.from(Task.class);
        count.select(cb.count(countRoot)).where(predicates(cb, countRoot, search));
        long total = em.createQuery(count).getSingleResult();
        if (total == 0) {
            return new TaskSearch.Result(List.of(), 0);
        }

        CriteriaQuery<Task> query = cb.createQuery(Task.class);
        Root<Task> root = query.from(Task.class);
        query.select(root).where(predicates(cb, root, search)).orderBy(orders(cb, root, search.orders()));
        List<Task> content = em.createQuery(query)
                .setFirstResult(search.page() * search.size())
                .setMaxResults(search.size())
                .getResultList();
        return new TaskSearch.Result(content, total);
    }

    private static Predicate[] predicates(CriteriaBuilder cb, Root<Task> task, TaskSearch search) {
        List<Predicate> where = new ArrayList<>();
        if (search.teamId() != null) {
            where.add(cb.equal(task.get("teamId"), search.teamId()));
        }
        if (search.unassigned()) {
            where.add(cb.isNull(task.get("assigneeId")));
        } else if (search.assigneeId() != null) {
            where.add(cb.equal(task.get("assigneeId"), search.assigneeId()));
        }
        if (search.meetingId() != null) {
            where.add(cb.equal(task.get("meetingId"), search.meetingId()));
        }
        where.add(task.get("status").in(search.statuses()));
        if (search.priority() != null) {
            where.add(cb.equal(task.get("priority"), search.priority()));
        }
        if (search.due() != null) {
            Expression<java.time.Instant> dueAt = task.get("dueAt");
            switch (search.due()) {
                // Quá hạn: hạn đã qua và việc chưa xong (mục 9.4).
                case OVERDUE -> {
                    where.add(cb.lessThan(dueAt, search.now()));
                    where.add(task.get("status").in(TaskStatus.OPEN, TaskStatus.IN_PROGRESS));
                }
                case NEXT_7_DAYS -> {
                    where.add(cb.greaterThanOrEqualTo(dueAt, search.now()));
                    where.add(cb.lessThan(dueAt, search.now().plus(7, ChronoUnit.DAYS)));
                }
                case NONE -> where.add(cb.isNull(dueAt));
            }
        }
        if (search.query() != null && !search.query().isBlank()) {
            String pattern = "%" + escapeLike(search.query().strip().toLowerCase(Locale.ROOT)) + "%";
            where.add(cb.like(cb.lower(task.get("title")), pattern, '\\'));
        }
        return where.toArray(Predicate[]::new);
    }

    private static List<Order> orders(CriteriaBuilder cb, Root<Task> task, List<TaskSearch.Order> requested) {
        List<Order> orders = new ArrayList<>();
        for (TaskSearch.Order order : requested) {
            switch (order.field()) {
                case DUE_AT -> {
                    // Việc không hạn luôn xếp cuối, kể cả khi sort giảm dần.
                    orders.add(cb.asc(cb.selectCase().when(cb.isNull(task.get("dueAt")), 1).otherwise(0)));
                    orders.add(direction(cb, task.get("dueAt"), order.ascending()));
                }
                case PRIORITY -> orders.add(direction(cb, cb.selectCase(task.get("priority"))
                        .when(Priority.HIGH, 3).when(Priority.MEDIUM, 2).otherwise(1), order.ascending()));
                case CREATED_AT -> orders.add(direction(cb, task.get("createdAt"), order.ascending()));
                case UPDATED_AT -> orders.add(direction(cb, task.get("updatedAt"), order.ascending()));
            }
        }
        // Thứ tự ổn định giữa các trang.
        orders.add(cb.asc(task.get("id")));
        return orders;
    }

    private static Order direction(CriteriaBuilder cb, Expression<?> expression, boolean ascending) {
        return ascending ? cb.asc(expression) : cb.desc(expression);
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
