package vn.meetmate.task.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.meetmate.task.common.TaskStatus;
import vn.meetmate.task.entity.Task;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TaskRepository extends JpaRepository<Task, UUID> {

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
}
