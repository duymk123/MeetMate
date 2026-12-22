package vn.meetmate.task.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.meetmate.task.common.TaskStatus;
import vn.meetmate.task.entity.Task;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TaskRepository extends JpaRepository<Task, UUID> {

    /** Khóa theo thứ tự cố định để không gỡ nhầm việc vừa chuyển cho người khác. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<Task> findByTeamIdAndAssigneeIdAndStatusInOrderById(UUID teamId, UUID assigneeId,
                                                            Collection<TaskStatus> statuses);

    /**
     * UC-TASK-01 A3: xóa cứng việc còn SUGGESTED khi trích xuất lại. task_sources, task_history xóa theo
     * ON DELETE CASCADE.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from Task t where t.meetingId = :meetingId and t.status = vn.meetmate.task.common.TaskStatus.SUGGESTED")
    int deleteSuggestedByMeetingId(@Param("meetingId") UUID meetingId);

    /** Việc chờ duyệt (và đã loại nếu cần) của một cuộc họp, theo thứ tự tạo. */
    List<Task> findByMeetingIdAndStatusInOrderByCreatedAtAscIdAsc(UUID meetingId, Collection<TaskStatus> statuses);

    /** Tab "Chờ duyệt" của trưởng nhóm: mọi cuộc họp trong nhóm. */
    List<Task> findByTeamIdAndStatusInOrderByMeetingStartedAtDescCreatedAtAscIdAsc(UUID teamId,
                                                                                    Collection<TaskStatus> statuses);

    /** Tab "Chờ duyệt" của thành viên: chỉ cuộc họp người đó chủ trì. */
    List<Task> findByTeamIdAndMeetingHostIdAndStatusInOrderByMeetingStartedAtDescCreatedAtAscIdAsc(
            UUID teamId, UUID meetingHostId, Collection<TaskStatus> statuses);

    /** P9: request gửi lại cùng Idempotency-Key. */
    Optional<Task> findByCreatedByAndIdempotencyKey(UUID createdBy, String idempotencyKey);

    /** itemKey đã tạo của một lần trích xuất: message khác messageId cùng generation không tạo trùng. */
    @Query("select t.aiItemKey from Task t where t.meetingId = :meetingId and t.aiGeneration = :generation")
    List<String> findAiItemKeys(@Param("meetingId") UUID meetingId, @Param("generation") int generation);

    /** UC-TASK-07 bước 1: việc còn tối đa 24 giờ tới hạn, có người phụ trách, chưa nhắc với hạn hiện tại. */
    @Query("select t.id from Task t where t.status in :statuses and t.assigneeId is not null"
            + " and t.dueSoonNotifiedAt is null and t.dueAt > :now and t.dueAt <= :until order by t.dueAt asc, t.id asc")
    List<UUID> findDueSoonIds(@Param("statuses") Collection<TaskStatus> statuses, @Param("now") Instant now,
                              @Param("until") Instant until, Pageable page);

    /** UC-TASK-07 bước 3: việc đã qua hạn, có người phụ trách, chưa báo quá hạn với hạn hiện tại. */
    @Query("select t.id from Task t where t.status in :statuses and t.assigneeId is not null"
            + " and t.overdueNotifiedAt is null and t.dueAt <= :now order by t.dueAt asc, t.id asc")
    List<UUID> findOverdueIds(@Param("statuses") Collection<TaskStatus> statuses, @Param("now") Instant now,
                              Pageable page);

    /**
     * Đặt cờ đã nhắc gần hạn khi việc chưa đổi từ lúc đọc (cùng version). Không tăng version để người đang sửa việc
     * không bị CONCURRENT_UPDATE vì lần nhắc. Trả 0 khi việc vừa đổi hoặc instance khác đã nhắc.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Task t set t.dueSoonNotifiedAt = :at"
            + " where t.id = :id and t.version = :version and t.dueSoonNotifiedAt is null")
    int markDueSoonNotified(@Param("id") UUID id, @Param("version") long version, @Param("at") Instant at);

    /** Như {@link #markDueSoonNotified} cho cờ báo quá hạn. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Task t set t.overdueNotifiedAt = :at"
            + " where t.id = :id and t.version = :version and t.overdueNotifiedAt is null")
    int markOverdueNotified(@Param("id") UUID id, @Param("version") long version, @Param("at") Instant at);

    /** UC-ADM-05: số việc tạo từ from, theo trạng thái và nguồn. Phần tử: TaskStatus, TaskOrigin, Long. */
    @Query("select t.status, t.origin, count(t) from Task t where t.createdAt >= :from group by t.status, t.origin")
    List<Object[]> countCreatedSince(@Param("from") Instant from);

    /** UC-ADM-05: số việc gợi ý được chủ trì duyệt từ from, theo trạng thái sau duyệt. Phần tử: TaskStatus, Long. */
    @Query("select t.status, count(t) from Task t where t.origin = vn.meetmate.task.common.TaskOrigin.AI"
            + " and t.reviewedAt >= :from group by t.status")
    List<Object[]> countReviewedSince(@Param("from") Instant from);
}
