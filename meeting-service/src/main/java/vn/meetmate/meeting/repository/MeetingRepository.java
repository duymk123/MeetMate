package vn.meetmate.meeting.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.meetmate.meeting.common.MeetingStatus;
import vn.meetmate.meeting.entity.Meeting;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface MeetingRepository extends JpaRepository<Meeting, UUID>, MeetingQueries {

    /**
     * Đọc cuộc họp với khóa chia sẻ (SELECT ... FOR SHARE) trong transaction đồng ý, vào phòng, rời phòng. Lần sửa
     * chính sách (termsVersion) hay kết thúc cuộc họp phải chờ transaction này xong, nên không có đồng ý ghi theo
     * termsVersion vừa bị thay, cũng không có người vào phòng sau khi cuộc họp đã kết thúc.
     */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select m from Meeting m where m.id = :id")
    Optional<Meeting> findByIdForShare(@Param("id") UUID id);

    /** Gửi lặp cùng Idempotency-Key (UC-MEET-01 E5); key theo người tạo. */
    Optional<Meeting> findByHostIdAndIdempotencyKey(UUID hostId, String idempotencyKey);

    /**
     * UC-MEET-02 A1: chuyển SCHEDULED sang CANCELLED có điều kiện, tăng version. Trả 0 khi cuộc họp đã đổi trạng
     * thái; chỉ bên cập nhật được mới phát meeting.cancelled.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Meeting m set m.status = :cancelled, m.cancelledAt = :at, m.cancelledBy = :by,"
            + " m.cancelReason = :reason, m.updatedAt = :at, m.version = m.version + 1"
            + " where m.id = :id and m.status = :scheduled")
    int cancel(@Param("id") UUID id, @Param("by") UUID by, @Param("reason") String reason, @Param("at") Instant at,
               @Param("scheduled") MeetingStatus scheduled, @Param("cancelled") MeetingStatus cancelled);

    /** Người dùng đã đồng ý termsVersion hiện tại chưa (BR-MEET-05). */
    @Query(value = "SELECT COUNT(*) FROM meeting_consents c JOIN meetings m ON m.id = c.meeting_id"
            + " WHERE c.meeting_id = :meetingId AND c.user_id = :userId AND c.terms_version = m.terms_version",
            nativeQuery = true)
    long countCurrentConsents(@Param("meetingId") String meetingId, @Param("userId") String userId);

    /** minutes.status của cuộc họp; rỗng khi chưa có biên bản (bảng minutes chưa có entity, thêm ở UC-SUM-01). */
    @Query(value = "SELECT status FROM minutes WHERE meeting_id = :meetingId", nativeQuery = true)
    Optional<String> findMinutesStatus(@Param("meetingId") String meetingId);
}
