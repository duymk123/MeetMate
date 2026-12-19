package vn.meetmate.focus.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.meetmate.focus.entity.FocusWarning;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FocusWarningRepository extends JpaRepository<FocusWarning, UUID> {

    /** Tuần tự hóa xác nhận, giải trình và xử lý trên cùng một cảnh báo. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select w from FocusWarning w where w.id = :id")
    Optional<FocusWarning> findByIdForUpdate(@Param("id") UUID id);

    /** Cuộc họp của cảnh báo, rỗng khi không tồn tại hoặc của người khác. Không nạp entity trước khi có khóa. */
    @Query("select w.meetingId from FocusWarning w where w.id = :id and w.userId = :userId")
    Optional<UUID> findMeetingIdOfOwn(@Param("id") UUID id, @Param("userId") UUID userId);

    /** Gửi lặp cùng clientEventId (uk_focus_warnings_client_event). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select w from FocusWarning w where w.sessionId = :sessionId and w.clientEventId = :clientEventId")
    Optional<FocusWarning> findByClientEventForUpdate(@Param("sessionId") UUID sessionId,
                                                      @Param("clientEventId") UUID clientEventId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select w from FocusWarning w where w.sessionId = :sessionId and w.endedAt is null")
    List<FocusWarning> findOpenForUpdate(@Param("sessionId") UUID sessionId);

    @Query("select count(distinct w.userId) from FocusWarning w where w.meetingId = :meetingId and w.endedAt is null")
    long countDistracted(@Param("meetingId") UUID meetingId);

    List<FocusWarning> findByMeetingIdAndUserIdOrderByStartedAtAscIdAsc(UUID meetingId, UUID userId);

    List<FocusWarning> findByMeetingIdOrderByStartedAtAscIdAsc(UUID meetingId);

    /** Chặn xử lý giải trình chen vào lúc job đang tính số liệu không tên rồi xóa. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select w from FocusWarning w where w.meetingId = :meetingId")
    List<FocusWarning> findByMeetingIdForUpdate(@Param("meetingId") UUID meetingId);
}
